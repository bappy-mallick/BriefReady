package auren.briefready.service;

import auren.briefready.dto.BriefDto.AnalyzeResponse;
import auren.briefready.dto.BriefDto.ExtractedItem;
import auren.briefready.dto.BriefDto.RequirementStatus;
import auren.briefready.dto.BriefDto.RuleFlag;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class BriefAssemblyService {

    private static final Pattern NUMBER_OR_PERCENT_PATTERN = Pattern.compile("\\b\\d+(?:\\.\\d+)?%?");

    public AnalyzeResponse assemble(
            String originalText,
            String projectType,
            String aiMode,
            List<RuleFlag> ruleFlags,
            List<String> checklistItems,
            List<ExtractedItem> verifiedItems
    ) {
        List<ExtractedItem> confirmed = new ArrayList<>();
        List<ExtractedItem> unclear = new ArrayList<>();
        List<ExtractedItem> rawMissing = new ArrayList<>();

        for (ExtractedItem item : verifiedItems) {
            // Reject garbage budget quotes like "rs, " that have no digits or currency symbols
            if (item.category() != null && item.category().toLowerCase().contains("budget")
                    && item.status() == RequirementStatus.CONFIRMED) {
                String q = item.quote() != null ? item.quote() : "";
                if (!q.matches(".*(\\d|[₹$€£]).*")) {
                    continue;
                }
            }
            // 1. Strip invented numbers/percentages not present in originalText (e.g. "50% mobile-friendly")
            String cleanRequirement = sanitizeInventedNumbers(item.requirement(), originalText);
            // 2. Fix wrong category mapping (e.g. pages mapped to "Primary goal")
            String cleanCategory = fixCategoryMapping(item.category(), cleanRequirement, item.quote());

            ExtractedItem cleaned = new ExtractedItem(
                    cleanCategory,
                    cleanRequirement,
                    item.status(),
                    item.quote(),
                    item.quoteVerified(),
                    item.reason(),
                    item.startIndex(),
                    item.endIndex()
            );

            if (cleaned.status() == RequirementStatus.CONFIRMED) {
                confirmed.add(cleaned);
            } else if (cleaned.status() == RequirementStatus.UNCLEAR) {
                unclear.add(cleaned);
            } else {
                rawMissing.add(cleaned);
            }
        }

        // 3. Ensure VAGUE_WORD rule flags (e.g. "modern") always appear in `unclear`
        promoteVagueFlagsToUnclear(originalText, ruleFlags, unclear);

        // 4. Ensure "Home" page is not skipped when Home page is explicitly mentioned
        ensureHomePageExtracted(originalText, projectType, confirmed);

        // 5. Deduplicate missing items while preserving order
        Map<String, ExtractedItem> uniqueMissingMap = new LinkedHashMap<>();
        for (ExtractedItem item : rawMissing) {
            String key = normalizeKey(item.requirement());
            if (!key.isBlank() && !isCoveredBy(item.requirement(), confirmed, unclear)) {
                uniqueMissingMap.putIfAbsent(key, item);
            }
        }

        // 6. Ensure every standard checklist item (e.g. Primary goal, Launch deadline, Revisions) is accounted for
        for (String checkItem : checklistItems) {
            String key = normalizeKey(checkItem);
            if (!uniqueMissingMap.containsKey(key) && !isCoveredBy(checkItem, confirmed, unclear)) {
                uniqueMissingMap.put(key, new ExtractedItem(
                        checkItem,
                        checkItem,
                        RequirementStatus.MISSING,
                        null,
                        false,
                        "Not mentioned in request",
                        null,
                        null
                ));
            }
        }
        List<ExtractedItem> missing = new ArrayList<>(uniqueMissingMap.values());

        // 7. Consistent Clarity Score (confirmed=1.0, unclear=0.4, missing=0.0)
        int total = confirmed.size() + unclear.size() + missing.size();
        int clarityScore = total == 0
                ? 0
                : (int) Math.round(((confirmed.size() + (unclear.size() * 0.4)) / total) * 100.0);

        // 8. Populate draftBrief with real extracted values
        String budget = findBudget(ruleFlags, confirmed);
        String timeline = findTimeline(ruleFlags, confirmed, unclear);
        String scope = buildScopeSummary(ruleFlags, confirmed);

        Map<String, String> draftBrief = new LinkedHashMap<>();
        draftBrief.put("Project Type", projectType);
        draftBrief.put("Budget", budget);
        draftBrief.put("Timeline", timeline);
        draftBrief.put("Scope / Volume", scope);
        draftBrief.put("Confirmed Requirements Count", String.valueOf(confirmed.size()));
        draftBrief.put("Open Clarifications", String.valueOf(unclear.size() + missing.size()));

        // 9. Generate real, sanitized deliverables
        List<String> deliverablesChecklist = buildDeliverables(projectType, confirmed);

        // 10. Generate unique client questions only from unclear + missing
        Set<String> questionSet = new LinkedHashSet<>();
        for (ExtractedItem u : unclear) {
            String target = (u.quote() != null && !u.quote().isBlank()) ? u.quote() : u.requirement();
            questionSet.add("Could you clarify what you mean by \"" + target + "\"?");
        }
        for (ExtractedItem m : missing) {
            questionSet.add("Please confirm: " + m.requirement() + ".");
        }
        List<String> clientQuestions = new ArrayList<>(questionSet);

        return new AnalyzeResponse(
                originalText,
                projectType,
                clarityScore,
                aiMode,
                ruleFlags,
                checklistItems,
                confirmed,
                unclear,
                missing,
                draftBrief,
                deliverablesChecklist,
                clientQuestions
        );
    }

    private String sanitizeInventedNumbers(String requirement, String originalText) {
        if (requirement == null || requirement.isBlank()) return "";
        String lowerOriginal = originalText.toLowerCase();
        Matcher matcher = NUMBER_OR_PERCENT_PATTERN.matcher(requirement);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            String token = matcher.group();
            // If the SLM invented a number or percentage (like "50%") not in the raw text, strip it
            if (!lowerOriginal.contains(token.toLowerCase())) {
                matcher.appendReplacement(sb, "");
            } else {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(token));
            }
        }
        matcher.appendTail(sb);
        String cleaned = sb.toString()
                .replaceAll("^\\s*%+\\s*", "")
                .replaceAll("\\s{2,}", " ")
                .trim();
        if (!cleaned.isEmpty()) {
            cleaned = Character.toUpperCase(cleaned.charAt(0)) + cleaned.substring(1);
        }
        return cleaned.isEmpty() ? requirement : cleaned;
    }

    private String fixCategoryMapping(String category, String requirement, String quote) {
        String cat = category != null ? category : "General";
        String combined = (requirement + " " + (quote != null ? quote : "")).toLowerCase();
        boolean isPagesItem = combined.contains("page") || combined.contains("home")
                || combined.contains("about") || combined.contains("services")
                || combined.contains("pricing") || combined.contains("contact page");

        if (isPagesItem && cat.toLowerCase().contains("primary goal")) {
            return "Pages required (Home, About, Services, Contact, etc.)";
        }
        boolean isDesignItem = combined.contains("mobile-friendly") || combined.contains("responsive")
                || combined.contains("modern") || combined.contains("design");

        if (isDesignItem && cat.toLowerCase().contains("revision")) {
            return "Design style / reference sites";
        }
        return cat;
    }

    private void promoteVagueFlagsToUnclear(String originalText, List<RuleFlag> ruleFlags, List<ExtractedItem> unclear) {
        String lowerText = originalText.toLowerCase();
        for (RuleFlag flag : ruleFlags) {
            if (!"VAGUE_WORD".equals(flag.type()) || flag.match() == null || flag.match().isBlank()) {
                continue;
            }
            String matchLower = flag.match().toLowerCase();
            boolean alreadyUnclear = unclear.stream().anyMatch(u ->
                    (u.quote() != null && u.quote().toLowerCase().contains(matchLower))
                            || u.requirement().toLowerCase().contains(matchLower));

            if (!alreadyUnclear) {
                int start = lowerText.indexOf(matchLower);
                Integer startIndex = start >= 0 ? start : null;
                Integer endIndex = start >= 0 ? start + flag.match().length() : null;
                unclear.add(new ExtractedItem(
                        "Design style / reference sites",
                        "Vague requirement phrasing: \"" + flag.match() + "\"",
                        RequirementStatus.UNCLEAR,
                        flag.match(),
                        startIndex != null,
                        flag.note(),
                        startIndex,
                        endIndex
                ));
            }
        }
    }

    private void ensureHomePageExtracted(String originalText, String projectType, List<ExtractedItem> confirmed) {
        if (!"Website".equalsIgnoreCase(projectType)) return;
        String lower = originalText.toLowerCase();
        int idx = lower.indexOf("home");
        if (idx < 0) return;

        boolean alreadyExtracted = confirmed.stream().anyMatch(c ->
                (c.quote() != null && c.quote().toLowerCase().contains("home"))
                        || c.requirement().toLowerCase().contains("home"));

        if (!alreadyExtracted) {
            String exactQuote = originalText.substring(idx, idx + 4);
            confirmed.add(new ExtractedItem(
                    "Pages required (Home, About, Services, Contact, etc.)",
                    "Home page required",
                    RequirementStatus.CONFIRMED,
                    exactQuote,
                    true,
                    "Explicitly mentioned in request",
                    idx,
                    idx + 4
            ));
        }
    }

    private String findBudget(List<RuleFlag> ruleFlags, List<ExtractedItem> confirmed) {
        for (RuleFlag flag : ruleFlags) {
            if ("BUDGET_DETECTED".equals(flag.type()) && flag.match() != null && !flag.match().isBlank()) {
                return flag.match();
            }
        }
        for (ExtractedItem item : confirmed) {
            if (item.category().toLowerCase().contains("budget") && item.quote() != null) {
                return item.quote();
            }
        }
        return "To be confirmed";
    }

    private String findTimeline(List<RuleFlag> ruleFlags, List<ExtractedItem> confirmed, List<ExtractedItem> unclear) {
        for (RuleFlag flag : ruleFlags) {
            if ("DATE_DETECTED".equals(flag.type()) && flag.match() != null && !flag.match().isBlank()) {
                return flag.match();
            }
        }
        for (ExtractedItem item : confirmed) {
            String cat = item.category().toLowerCase();
            if ((cat.contains("deadline") || cat.contains("timeline")) && item.quote() != null) {
                return item.quote();
            }
        }
        for (ExtractedItem item : unclear) {
            String cat = item.category().toLowerCase();
            if ((cat.contains("deadline") || cat.contains("timeline")) && item.quote() != null) {
                return item.quote() + " (needs clarification)";
            }
        }
        return "To be confirmed";
    }

    private String buildScopeSummary(List<RuleFlag> ruleFlags, List<ExtractedItem> confirmed) {
        Set<String> parts = new LinkedHashSet<>();

        for (RuleFlag flag : ruleFlags) {
            if ("COUNT_DETECTED".equals(flag.type()) && flag.match() != null && !flag.match().isBlank()) {
                parts.add(flag.match());
            }
        }
        for (ExtractedItem item : confirmed) {
            String cat = item.category().toLowerCase();
            if (cat.contains("budget") || cat.contains("deadline") || cat.contains("timeline")) {
                continue;
            }
            if (item.quote() != null && !item.quote().isBlank()) {
                parts.add(item.quote());
            } else if (item.requirement() != null && !item.requirement().isBlank()) {
                parts.add(item.requirement());
            }
        }

        return parts.isEmpty() ? "To be confirmed" : String.join(", ", parts);
    }

    private List<String> buildDeliverables(String projectType, List<ExtractedItem> confirmed) {
        Set<String> deliverables = new LinkedHashSet<>();

        for (ExtractedItem item : confirmed) {
            String cat = item.category().toLowerCase();
            String text = (item.requirement() + " " + (item.quote() != null ? item.quote() : "")).toLowerCase();

            if (cat.contains("budget") || cat.contains("deadline") || cat.contains("timeline")) {
                continue;
            } else if (cat.contains("platform") || text.contains("ios") || text.contains("android")) {
                deliverables.add("Build and package " + projectType + " for " + (item.quote() != null ? item.quote() : "target platforms"));
            } else if (text.contains("mobile-friendly") || text.contains("responsive")) {
                deliverables.add("Implement responsive, mobile-friendly UI layout");
            } else if (text.contains("whatsapp")) {
                deliverables.add("Integrate WhatsApp chat/contact action");
            } else if (text.contains("contact form")) {
                deliverables.add("Build and validate contact form");
            } else if (text.contains("push") || text.contains("notification") || text.contains("reminder")) {
                deliverables.add("Integrate push notification and reminder system");
            } else if (text.contains("book") || text.contains("slot") || text.contains("booking")) {
                deliverables.add("Develop booking and slot reservation module");
            } else if (text.contains("browse") || text.contains("catalog") || text.contains("class")) {
                deliverables.add("Build browsing interface for listings/classes");
            } else if (text.contains("payment") || text.contains("razorpay") || text.contains("stripe")) {
                deliverables.add("Integrate payment gateway (" + (item.quote() != null ? item.quote() : "checkout flow") + ")");
            } else {
                String cleanReq = item.requirement().replaceFirst("(?i)^\\w+:\\s*", "").trim();
                deliverables.add("Deliver: " + cleanReq);
            }
        }

        if (deliverables.isEmpty()) {
            deliverables.add("Core " + projectType + " setup and initial prototype");
        }
        return new ArrayList<>(deliverables);
    }

    private boolean isCoveredBy(String checklistItem, List<ExtractedItem> confirmed, List<ExtractedItem> unclear) {
        String key = normalizeKey(checklistItem);
        for (ExtractedItem item : confirmed) {
            if (normalizeKey(item.category()).equals(key) || categoriesOverlap(item.category(), checklistItem)) {
                return true;
            }
        }
        for (ExtractedItem item : unclear) {
            if (normalizeKey(item.category()).equals(key) || categoriesOverlap(item.category(), checklistItem)) {
                return true;
            }
        }
        return false;
    }

    private boolean categoriesOverlap(String a, String b) {
        String na = normalizeKey(a);
        String nb = normalizeKey(b);
        return !na.isBlank() && !nb.isBlank() && (na.contains(nb) || nb.contains(na));
    }

    private String normalizeKey(String text) {
        if (text == null) return "";
        return text.toLowerCase()
                .replaceAll("\\([^)]*\\)", "")
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
    }
}