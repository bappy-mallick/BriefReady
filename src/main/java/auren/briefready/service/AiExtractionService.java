package auren.briefready.service;

import auren.briefready.dto.BriefDto.ExtractedItem;
import auren.briefready.dto.BriefDto.RequirementStatus;
import auren.briefready.dto.BriefDto.RuleFlag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class AiExtractionService {

    @Value("${app.ai.slm-url:}")
    private String slmUrl;

    public record ExtractionResult(String aiMode, List<ExtractedItem> items) {}

    public ExtractionResult extract(String rawText, String projectType,
                                    List<RuleFlag> ruleFlags, List<String> checklist) {
        // Once Ashish's Python/Qwen2.5-3B-Instruct endpoint is live, wire the HTTP POST call here
        if (slmUrl != null && !slmUrl.isBlank()) {
            try {
                // Placeholder for live Hugging Face SLM call with retry
                // return new ExtractionResult("SLM_LIVE", callSlm(...));
            } catch (Exception ignored) {
                // Fall through cleanly to deterministic fallback
            }
        }

        return new ExtractionResult("RULE_FALLBACK", runFallback(rawText, projectType, ruleFlags, checklist));
    }

    private List<ExtractedItem> runFallback(String rawText, String projectType,
                                            List<RuleFlag> ruleFlags, List<String> checklist) {
        List<ExtractedItem> items = new ArrayList<>();
        String lower = rawText.toLowerCase();

        // Surface Stage 1 flags directly as items with exact quotes
        for (RuleFlag flag : ruleFlags) {
            switch (flag.type()) {
                case "VAGUE_WORD" -> items.add(new ExtractedItem(
                        "Clarity",
                        "Vague requirement phrasing: \"" + flag.match() + "\"",
                        RequirementStatus.UNCLEAR,
                        flag.match(),
                        false,
                        flag.note()
                ));
                case "BUDGET_DETECTED" -> items.add(new ExtractedItem(
                        "Budget",
                        "Budget mentioned: " + flag.match(),
                        RequirementStatus.CONFIRMED,
                        flag.match(),
                        false,
                        "Detected in client request."
                ));
                case "DATE_DETECTED" -> items.add(new ExtractedItem(
                        "Timeline",
                        "Timeline/deadline mentioned: " + flag.match(),
                        RequirementStatus.CONFIRMED,
                        flag.match(),
                        false,
                        "Detected in client request."
                ));
                case "COUNT_DETECTED" -> items.add(new ExtractedItem(
                        "Scope / Volume",
                        "Quantity specified: " + flag.match(),
                        RequirementStatus.CONFIRMED,
                        flag.match(),
                        false,
                        "Detected in client request."
                ));
            }
        }

        // Check project type itself
        if (!projectType.equals("General")) {
            items.add(new ExtractedItem(
                    "Project Type",
                    projectType + " project requested",
                    RequirementStatus.CONFIRMED,
                    findBestSnippet(rawText, projectType),
                    false,
                    "Inferred from project keywords."
            ));
        }

        // Compare against Stage 2 RAG checklist to flag missing items
        for (String checkItem : checklist) {
            String checkLower = checkItem.toLowerCase();
            boolean covered =
                    (checkLower.contains("budget") && hasFlag(ruleFlags, "BUDGET_DETECTED")) ||
                            (checkLower.contains("deadline") && hasFlag(ruleFlags, "DATE_DETECTED")) ||
                            (checkLower.contains("pages") && lower.contains("page")) ||
                            (checkLower.contains("payment") && (lower.contains("payment") || lower.contains("stripe") || lower.contains("razorpay"))) ||
                            (checkLower.contains("hosting") && (lower.contains("host") || lower.contains("domain"))) ||
                            (checkLower.contains("revision") && lower.contains("revision"));

            if (!covered) {
                items.add(new ExtractedItem(
                        "Checklist",
                        checkItem,
                        RequirementStatus.MISSING,
                        null,
                        false,
                        "Standard " + projectType + " decision not specified in the request."
                ));
            }
        }

        return items;
    }

    private boolean hasFlag(List<RuleFlag> flags, String type) {
        return flags.stream().anyMatch(f -> f.type().equals(type));
    }

    private String findBestSnippet(String rawText, String projectType) {
        String lower = rawText.toLowerCase();
        String[] keys = switch (projectType) {
            case "E-commerce" -> new String[]{"e-commerce", "ecommerce", "online store", "shop"};
            case "Mobile App" -> new String[]{"mobile app", "android", "ios", "app"};
            case "Website" -> new String[]{"website", "site", "landing page", "web app"};
            default -> new String[]{};
        };
        for (String k : keys) {
            int idx = lower.indexOf(k);
            if (idx >= 0) {
                return rawText.substring(idx, idx + k.length());
            }
        }
        return null;
    }
}