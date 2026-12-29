package auren.briefready.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;

public class BriefDto {

    public record AnalyzeRequest(
            @NotBlank(message = "Client request text cannot be empty.")
            @Size(max = 15000, message = "Client request text is too long (max 15,000 characters).")
            String requestText
    ) {}

    public enum RequirementStatus {
        CONFIRMED,
        UNCLEAR,
        MISSING
    }

    public record ExtractedItem(
            String category,          // e.g., "Budget", "Timeline", "Pages", "Payments"
            String requirement,       // short readable summary
            RequirementStatus status, // CONFIRMED, UNCLEAR, or MISSING
            String quote,             // exact quote from client text (null if MISSING)
            boolean quoteVerified,    // true only if verbatim check passes in Stage 4
            String reason,            // why it's flagged (e.g., "Vague term: 'ASAP'")
            Integer startIndex,       // start char offset in originalText for click-to-highlight (null if unverified/MISSING)
            Integer endIndex          // end char offset in originalText (null if unverified/MISSING)
    ) {}

    public record RuleFlag(
            String type,   // "VAGUE_WORD", "BUDGET_DETECTED", "DATE_DETECTED", "COUNT_DETECTED"
            String match,  // exact matched word/phrase
            String note
    ) {}

    // Contract for Ashish's Python/Qwen2.5-3B-Instruct service
    public record SlmRequest(
            String rawText,
            String projectType,
            List<String> checklist
    ) {}

    public record SlmItem(
            String category,
            String requirement,
            String status, // "CONFIRMED", "UNCLEAR", or "MISSING"
            String quote,
            String reason
    ) {}

    public record SlmResponse(
            List<SlmItem> items
    ) {}

    public record AnalyzeResponse(
            String originalText,
            String projectType,                  // "Website", "E-commerce", "Mobile App", "General"
            int clarityScore,                    // 0 to 100
            String aiMode,                       // "SLM_LIVE" or "RULE_FALLBACK"
            List<RuleFlag> ruleFlags,            // Stage 1 output
            List<String> checklistItems,         // Stage 2 RAG checklist used
            List<ExtractedItem> confirmed,       // Verified CONFIRMED items
            List<ExtractedItem> unclear,         // UNCLEAR + downgraded unverified quotes
            List<ExtractedItem> missing,         // MISSING items from checklist
            Map<String, String> draftBrief,      // Confirmed values or "To be confirmed"
            List<String> deliverablesChecklist,  // Built ONLY from confirmed items
            List<String> clientQuestions         // Prioritized copyable questions
    ) {}
}