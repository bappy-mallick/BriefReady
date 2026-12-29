package auren.briefready.service;

import auren.briefready.dto.BriefDto.ExtractedItem;
import auren.briefready.dto.BriefDto.RequirementStatus;
import auren.briefready.dto.BriefDto.RuleFlag;
import auren.briefready.dto.BriefDto.SlmItem;
import auren.briefready.dto.BriefDto.SlmRequest;
import auren.briefready.dto.BriefDto.SlmResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Service
public class AiExtractionService {

    private static final Logger log = LoggerFactory.getLogger(AiExtractionService.class);

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${app.ai.slm-url:}")
    private String slmUrl;

    @Value("${app.ai.slm-api-key:}")
    private String slmApiKey;

    @Value("${app.ai.timeout-seconds:30}")
    private int timeoutSeconds;

    public record ExtractionResult(String aiMode, List<ExtractedItem> items) {}

    public ExtractionResult extract(String rawText, String projectType,
                                    List<RuleFlag> ruleFlags, List<String> checklist) {
        if (slmUrl != null && !slmUrl.isBlank()) {
            for (int attempt = 1; attempt <= 2; attempt++) {
                try {
                    List<ExtractedItem> slmItems = callSlm(rawText, projectType, checklist);
                    if (!slmItems.isEmpty()) {
                        return new ExtractionResult("SLM_LIVE", slmItems);
                    }
                } catch (Exception ex) {
                    log.warn("SLM call attempt {} failed: {}", attempt, ex.getMessage());
                }
            }
            log.warn("SLM unavailable after retries; falling back to RULE_FALLBACK.");
        }

        return new ExtractionResult("RULE_FALLBACK", runFallback(rawText, projectType, ruleFlags, checklist));
    }

    private List<ExtractedItem> callSlm(String rawText, String projectType, List<String> checklist) throws Exception {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(timeoutSeconds));
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));

        RestClient.Builder builder = RestClient.builder().requestFactory(factory);
        RestClient client = builder.build();

        RestClient.RequestBodySpec request = client.post()
                .uri(slmUrl)
                .contentType(MediaType.APPLICATION_JSON);

        if (slmApiKey != null && !slmApiKey.isBlank()) {
            request.header("Authorization", "Bearer " + slmApiKey);
        }

        // Read as raw String first so application/octet-stream from Modal doesn't break deserialization
        String rawResponse = request
                .body(new SlmRequest(rawText, projectType, checklist))
                .exchange((req, res) -> {
                    if (res.getStatusCode().isError()) {
                        throw new RuntimeException("SLM HTTP " + res.getStatusCode());
                    }
                    return new String(res.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                });

        if (rawResponse == null || rawResponse.isBlank()) {
            return List.of();
        }

        SlmResponse response = objectMapper.readValue(rawResponse, SlmResponse.class);

        if (response == null || response.items() == null) {
            return List.of();
        }

        List<ExtractedItem> mapped = new ArrayList<>();
        for (SlmItem item : response.items()) {
            mapped.add(new ExtractedItem(
                    item.category() != null ? item.category() : "General",
                    item.requirement() != null ? item.requirement() : "",
                    parseStatus(item.status()),
                    item.quote(),
                    false,
                    item.reason() != null ? item.reason() : "Extracted by SLM.",
                    null,
                    null
            ));
        }
        return mapped;
    }

    private RequirementStatus parseStatus(String status) {
        if (status == null) return RequirementStatus.UNCLEAR;
        return switch (status.trim().toUpperCase()) {
            case "CONFIRMED" -> RequirementStatus.CONFIRMED;
            case "MISSING" -> RequirementStatus.MISSING;
            default -> RequirementStatus.UNCLEAR;
        };
    }

    private List<ExtractedItem> runFallback(String rawText, String projectType,
                                            List<RuleFlag> ruleFlags, List<String> checklist) {
        List<ExtractedItem> items = new ArrayList<>();
        String lower = rawText.toLowerCase();

        for (RuleFlag flag : ruleFlags) {
            switch (flag.type()) {
                case "VAGUE_WORD" -> items.add(new ExtractedItem(
                        "Clarity",
                        "Vague requirement phrasing: \"" + flag.match() + "\"",
                        RequirementStatus.UNCLEAR,
                        flag.match(),
                        false,
                        flag.note(),
                        null,
                        null
                ));
                case "BUDGET_DETECTED" -> items.add(new ExtractedItem(
                        "Budget",
                        "Budget mentioned: " + flag.match(),
                        RequirementStatus.CONFIRMED,
                        flag.match(),
                        false,
                        "Detected in client request.",
                        null,
                        null
                ));
                case "DATE_DETECTED" -> items.add(new ExtractedItem(
                        "Timeline",
                        "Timeline/deadline mentioned: " + flag.match(),
                        RequirementStatus.CONFIRMED,
                        flag.match(),
                        false,
                        "Detected in client request.",
                        null,
                        null
                ));
                case "COUNT_DETECTED" -> items.add(new ExtractedItem(
                        "Scope / Volume",
                        "Quantity specified: " + flag.match(),
                        RequirementStatus.CONFIRMED,
                        flag.match(),
                        false,
                        "Detected in client request.",
                        null,
                        null
                ));
            }
        }

        if (!projectType.equals("General")) {
            items.add(new ExtractedItem(
                    "Project Type",
                    projectType + " project requested",
                    RequirementStatus.CONFIRMED,
                    findBestSnippet(rawText, projectType),
                    false,
                    "Inferred from project keywords.",
                    null,
                    null
            ));
        }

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
                        "Standard " + projectType + " decision not specified in the request.",
                        null,
                        null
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