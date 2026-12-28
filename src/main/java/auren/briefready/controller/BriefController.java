package auren.briefready.controller;

import auren.briefready.dto.BriefDto.AnalyzeRequest;
import auren.briefready.dto.BriefDto.AnalyzeResponse;
import auren.briefready.service.BriefPipelineService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class BriefController {

    private final BriefPipelineService pipeline;

    public BriefController(BriefPipelineService pipeline) {
        this.pipeline = pipeline;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP", "service", "BriefReady Backend");
    }

    @PostMapping("/api/analyze")
    public AnalyzeResponse analyze(@Valid @RequestBody AnalyzeRequest request) {
        return pipeline.run(request.requestText());
    }
}