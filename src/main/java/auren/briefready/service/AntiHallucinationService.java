package auren.briefready.service;

import auren.briefready.dto.BriefDto.ExtractedItem;
import auren.briefready.dto.BriefDto.RequirementStatus;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class AntiHallucinationService {

    public List<ExtractedItem> verify(String rawText, List<ExtractedItem> items) {
        String lowerSource = rawText.toLowerCase();
        String normalizedSource = normalize(rawText);
        List<ExtractedItem> verified = new ArrayList<>();

        for (ExtractedItem item : items) {
            if (item.status() == RequirementStatus.MISSING) {
                verified.add(item);
                continue;
            }

            boolean existsVerbatim = item.quote() != null
                    && !item.quote().isBlank()
                    && normalizedSource.contains(normalize(item.quote()));

            Integer startIndex = null;
            Integer endIndex = null;
            if (existsVerbatim) {
                int idx = lowerSource.indexOf(item.quote().trim().toLowerCase());
                if (idx >= 0) {
                    startIndex = idx;
                    endIndex = idx + item.quote().trim().length();
                }
            }

            if (item.status() == RequirementStatus.CONFIRMED && !existsVerbatim) {
                verified.add(new ExtractedItem(
                        item.category(),
                        item.requirement(),
                        RequirementStatus.UNCLEAR,
                        item.quote(),
                        false,
                        "Auto-downgraded: quote could not be verified verbatim in the original request.",
                        null,
                        null
                ));
            } else {
                verified.add(new ExtractedItem(
                        item.category(),
                        item.requirement(),
                        item.status(),
                        item.quote(),
                        existsVerbatim,
                        item.reason(),
                        startIndex,
                        endIndex
                ));
            }
        }

        return verified;
    }

    private String normalize(String input) {
        return input == null ? "" : input.toLowerCase().replaceAll("\\s+", " ").trim();
    }
}