package auren.briefready.service;

import auren.briefready.dto.BriefDto.AnalyzeResponse;
import auren.briefready.dto.BriefDto.ExtractedItem;
import auren.briefready.dto.BriefDto.RequirementStatus;
import auren.briefready.dto.BriefDto.RuleFlag;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class BriefAssemblyService {

    public AnalyzeResponse assemble(String originalText,
                                    String projectType,
                                    String aiMode,
                                    List<RuleFlag> ruleFlags,
                                    List<String> checklistItems,
                                    List<ExtractedItem> verifiedItems) {

        List<ExtractedItem> confirmed = verifiedItems.stream()
                .filter(i -> i.status() == RequirementStatus.CONFIRMED)
                .toList();
        List<ExtractedItem> unclear = verifiedItems.stream()
                .filter(i -> i.status() == RequirementStatus.UNCLEAR)
                .toList();
        List<ExtractedItem> missing = verifiedItems.stream()
                .filter(i -> i.status() == RequirementStatus.MISSING)
                .toList();

        // Build draft brief: ONLY confirmed values, else "To be confirmed"
        Map<String, String> draftBrief = new LinkedHashMap<>();
        draftBrief.put("Project Type", projectType);
        draftBrief.put("Budget", findConfirmedQuote(confirmed, "Budget"));
        draftBrief.put("Timeline", findConfirmedQuote(confirmed, "Timeline"));
        draftBrief.put("Scope / Volume", findConfirmedQuote(confirmed, "Scope / Volume"));
        draftBrief.put("Confirmed Requirements Count", String.valueOf(confirmed.size()));
        draftBrief.put("Open Clarifications", String.valueOf(unclear.size() + missing.size()));

        // Deliverables checklist built ONLY from confirmed items
        List<String> deliverables = confirmed.stream()
                .map(i -> i.category() + ": " + i.requirement())
                .toList();

        // Prioritized client questions
        List<String> questions = new ArrayList<>();
        for (ExtractedItem item : unclear) {
            if (item.quote() != null && !item.quote().isBlank()) {
                questions.add("Could you clarify what you mean by \"" + item.quote() + "\"?");
            } else {
                questions.add("Could you clarify: " + item.requirement() + "?");
            }
        }
        for (ExtractedItem item : missing) {
            questions.add("Please confirm: " + item.requirement() + ".");
        }

        // Clarity Score (0–100%)
        int totalChecklist = Math.max(1, checklistItems.size());
        long missingCount = missing.size();
        int baseScore = (int) Math.round(((totalChecklist - missingCount) / (double) totalChecklist) * 100);
        int vaguePenalty = Math.min(30, unclear.size() * 6);
        int clarityScore = Math.max(0, Math.min(100, baseScore - vaguePenalty));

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
                deliverables,
                questions
        );
    }

    private String findConfirmedQuote(List<ExtractedItem> confirmed, String category) {
        return confirmed.stream()
                .filter(i -> i.category().equalsIgnoreCase(category) && i.quote() != null)
                .map(ExtractedItem::quote)
                .findFirst()
                .orElse("To be confirmed");
    }
}