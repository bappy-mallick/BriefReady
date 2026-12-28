package auren.briefready.service;

import auren.briefready.dto.BriefDto.AnalyzeResponse;
import auren.briefready.dto.BriefDto.ExtractedItem;
import auren.briefready.dto.BriefDto.RuleFlag;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class BriefPipelineService {

    private final RuleScannerService ruleScanner;
    private final RagChecklistService ragChecklist;
    private final AiExtractionService aiExtraction;
    private final AntiHallucinationService antiHallucination;
    private final BriefAssemblyService briefAssembly;

    public BriefPipelineService(RuleScannerService ruleScanner,
                                RagChecklistService ragChecklist,
                                AiExtractionService aiExtraction,
                                AntiHallucinationService antiHallucination,
                                BriefAssemblyService briefAssembly) {
        this.ruleScanner = ruleScanner;
        this.ragChecklist = ragChecklist;
        this.aiExtraction = aiExtraction;
        this.antiHallucination = antiHallucination;
        this.briefAssembly = briefAssembly;
    }

    public AnalyzeResponse run(String rawText) {
        // Stage 1: Simple Rules Pre-Scan
        List<RuleFlag> ruleFlags = ruleScanner.scan(rawText);

        // Stage 2: RAG Checklist
        String projectType = ragChecklist.detectProjectType(rawText);
        List<String> checklist = ragChecklist.getChecklist(projectType);

        // Stage 3: AI Extraction (SLM or deterministic fallback)
        AiExtractionService.ExtractionResult extraction =
                aiExtraction.extract(rawText, projectType, ruleFlags, checklist);

        // Stage 4: Anti-Hallucination Check (verbatim quote verification)
        List<ExtractedItem> verifiedItems = antiHallucination.verify(rawText, extraction.items());

        // Stage 5: Brief Assembly & Clarity Score
        return briefAssembly.assemble(
                rawText,
                projectType,
                extraction.aiMode(),
                ruleFlags,
                checklist,
                verifiedItems
        );
    }
}