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

    private static final List<String> KNOWN_PAGES = List.of(
            "Home", "About Us", "About", "Services", "Pricing",
            "Portfolio", "Blog", "Testimonials", "Contact"
    );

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
            // 1. Reject garbage budget quotes like "rs, " with no digits or currency symbols
            if (item.category() != null && item.category().toLowerCase().contains("budget")
                    && item.status() == RequirementStatus.CONFIRMED) {
                String q = item.quote() != null ? item.quote() : "";
                if (!q.matches(".*(\\d|[₹$€£]).*")) {
                    continue;
                }
            }

            // 2. Strip invented numbers/percentages not present in originalText
            String cleanRequirement = sanitizeInventedNumbers(item.requirement(), originalText);
            // 3. Fix wrong category mapping (revisions, pages, design)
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

        // 4. Promote VAGUE_WORD rule flags into `unclear`
        promoteVagueFlagsToUnclear(originalText, ruleFlags, unclear);

        // 5. Enrich missed explicit requirements (pages, integrations, CMS, tech, support)
        ensureAllPagesExtracted(originalText, projectType, confirmed);
        ensureExplicitFeaturesExtracted(originalText, projectType, confirmed);

        // 6. Deduplicate missing items while preserving order
        Map<String, ExtractedItem> uniqueMissingMap = new LinkedHashMap<>();
        for (ExtractedItem item : rawMissing) {
            String key = normalizeKey(item.requirement());
            if (!key.isBlank() && !isCoveredBy(item.requirement(), confirmed, unclear)) {
                uniqueMissingMap.putIfAbsent(key, item);
            }
        }

        // 7. Ensure every standard checklist item is accounted for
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

        // 8. Consistent Clarity Score (confirmed=1.0, unclear=0.4, missing=0.0)
        int total = confirmed.size() + unclear.size() + missing.size();
        int clarityScore = total == 0
                ? 0
                : (int) Math.round(((confirmed.size() + (unclear.size() * 0.4)) / total) * 100.0);

        // 9. Populate draftBrief with real extracted values (excluding negated items)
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

        // 10. Generate actionable, negation-safe deliverables
        List<String> deliverablesChecklist = buildDeliverables(projectType, confirmed);

        // 11. Unique client questions only from unclear + missing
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

    private boolean isNegativeRequirement(ExtractedItem item) {
        String req = item.requirement() != null ? item.requirement().toLowerCase() : "";
        return req.startsWith("no ")
                || req.contains("do not include")
                || req.contains("don't include")
                || req.contains("not required")
                || req.contains("not included")
                || req.contains("without ");
    }

    private String sanitizeInventedNumbers(String requirement, String originalText) {
        if (requirement == null || requirement.isBlank()) return "";
        String lowerOriginal = originalText.toLowerCase();
        Matcher matcher = NUMBER_OR_PERCENT_PATTERN.matcher(requirement);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            String token = matcher.group();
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

        if (combined.contains("revision")) {
            return "Number of design revisions included";
        }

        boolean isPagesItem = combined.contains("page") || combined.contains("home")
                || combined.contains("about") || combined.contains("services")
                || combined.contains("pricing") || combined.contains("portfolio")
                || combined.contains("testimonial") || combined.contains("contact page");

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

    private void ensureAllPagesExtracted(String originalText, String projectType, List<ExtractedItem> confirmed) {
        if (!"Website".equalsIgnoreCase(projectType)) return;
        String lower = originalText.toLowerCase();
        String pageCategory = "Pages required (Home, About, Services, Contact, etc.)";

        for (String page : KNOWN_PAGES) {
            // Skip "About" if "About Us" is present
            if ("About".equals(page) && lower.contains("about us")) continue;

            Matcher m = Pattern.compile("\\b" + Pattern.quote(page) + "\\b", Pattern.CASE_INSENSITIVE).matcher(originalText);
            if (m.find()) {
                String pLower = page.toLowerCase();
                boolean exists = confirmed.stream().anyMatch(c ->
                        !isNegativeRequirement(c)
                                && ((c.quote() != null && c.quote().toLowerCase().contains(pLower))
                                || c.requirement().toLowerCase().contains(pLower + " page")));
                if (!exists) {
                    confirmed.add(new ExtractedItem(
                            pageCategory,
                            page + " page required",
                            RequirementStatus.CONFIRMED,
                            m.group(),
                            true,
                            "Explicitly mentioned in request",
                            m.start(),
                            m.end()
                    ));
                }
            }
        }
    }

    private void ensureExplicitFeaturesExtracted(String originalText, String projectType, List<ExtractedItem> confirmed) {
        String integrationsCat = "Website".equalsIgnoreCase(projectType)
                ? "Forms, CMS, or third-party integrations"
                : "Backend / API / third-party integrations";

        // Contact form
        addIfMatched(originalText, confirmed, integrationsCat,
                "Contact form with specified fields required",
                "contact form[^.,]*", "contact form");

        // WhatsApp integration
        addIfMatched(originalText, confirmed, integrationsCat,
                "WhatsApp integration required",
                "whatsapp integration", "whatsapp");

        // Google Maps
        addIfMatched(originalText, confirmed, integrationsCat,
                "Google Maps location integration required",
                "google maps(?: location)?", "google maps");

        // Social media links
        addIfMatched(originalText, confirmed, integrationsCat,
                "Social media links required",
                "social media links", "social media");

        // Google Analytics
        addIfMatched(originalText, confirmed, integrationsCat,
                "Google Analytics integration required",
                "google analytics(?: integration)?", "google analytics");

        // Blog / case studies
        addIfMatched(originalText, confirmed, integrationsCat,
                "Blog section for articles and case studies required",
                "blog section[^.]*", "case studies");

        // Admin panel / CMS
        addIfMatched(originalText, confirmed, integrationsCat,
                "Admin panel / CMS to manage content without editing code",
                "admin panel[^.]*", "admin panel");

        // Next.js / Tech stack
        addIfMatched(originalText, confirmed, "Design style / reference sites",
                "Developed using Next.js",
                "next\\.js", "next.js");

        // Multi-device responsiveness
        addIfMatched(originalText, confirmed, "Design style / reference sites",
                "Responsive across desktop, tablet, and mobile devices",
                "desktop,\\s*tablet\\s*(?:and|&)\\s*mobile(?: devices)?", "tablet");

        // Post-launch technical support
        addIfMatched(originalText, confirmed, "Number of design revisions included",
                "Post-launch technical support required",
                "\\d+\\s*(?:month|months|week|weeks|year|years)[^.]*post-launch[^.]*support", "post-launch");
    }

    private void addIfMatched(
            String originalText,
            List<ExtractedItem> confirmed,
            String category,
            String requirement,
            String regex,
            String dedupKeyword
    ) {
        boolean alreadyPresent = confirmed.stream().anyMatch(c ->
                !isNegativeRequirement(c)
                        && ((c.requirement() != null && c.requirement().toLowerCase().contains(dedupKeyword))
                        || (c.quote() != null && c.quote().toLowerCase().contains(dedupKeyword))));
        if (alreadyPresent) return;

        Matcher m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(originalText);
        if (m.find()) {
            String quote = m.group().trim();
            int start = m.start();
            int end = start + quote.length();
            confirmed.add(new ExtractedItem(
                    category,
                    requirement,
                    RequirementStatus.CONFIRMED,
                    quote,
                    true,
                    "Explicitly mentioned in request",
                    start,
                    end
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
            if (isNegativeRequirement(item)) {
                continue;
            }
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
            // Never turn negated exclusions into positive deliverables
            if (isNegativeRequirement(item)) {
                continue;
            }

            String cat = item.category().toLowerCase();
            String text = (item.requirement() + " " + (item.quote() != null ? item.quote() : "")).toLowerCase();

            if (cat.contains("budget") || cat.contains("deadline") || cat.contains("timeline")) {
                continue;
            } else if (cat.contains("platform") || text.contains("ios") || text.contains("android")) {
                deliverables.add("Build and package " + projectType + " for " + (item.quote() != null ? item.quote() : "target platforms"));
            } else if (text.contains("mobile-friendly") || text.contains("responsive") || text.contains("tablet")) {
                deliverables.add("Implement responsive UI across desktop, tablet, and mobile devices");
            } else if (text.contains("next.js")) {
                deliverables.add("Develop the frontend and routing architecture using Next.js");
            } else if (text.contains("admin panel") || text.contains("cms")) {
                deliverables.add("Build admin panel / CMS for managing blog posts, portfolio, and testimonials");
            } else if (text.contains("google maps")) {
                deliverables.add("Embed Google Maps location integration");
            } else if (text.contains("google analytics")) {
                deliverables.add("Configure Google Analytics tracking integration");
            } else if (text.contains("social media")) {
                deliverables.add("Add social media profile links");
            } else if (text.contains("whatsapp")) {
                deliverables.add("Integrate WhatsApp chat/contact action");
            } else if (text.contains("contact form")) {
                deliverables.add("Build and validate contact form with required fields");
            } else if (text.contains("seo")) {
                deliverables.add("Configure basic on-page SEO optimization");
            } else if (text.contains("post-launch") && text.contains("support")) {
                deliverables.add("Provide post-launch technical support (" + (item.quote() != null ? item.quote() : "as agreed") + ")");
            } else if (text.contains("push") || text.contains("notification") || text.contains("reminder")) {
                deliverables.add("Integrate push notification and reminder system");
            } else if (text.contains("book") || text.contains("slot") || text.contains("booking")) {
                deliverables.add("Develop booking and slot reservation module");
            } else if (text.contains("browse") || text.contains("catalog") || text.contains("class")) {
                deliverables.add("Build browsing interface for listings/classes");
            } else if (text.contains("payment") || text.contains("razorpay") || text.contains("stripe")) {
                deliverables.add("Integrate payment gateway (" + (item.quote() != null ? item.quote() : "checkout flow") + ")");
            } else {
                String cleanReq = item.requirement().replaceFirst("(?i)^[a-z ]+:\\s*", "").trim();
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