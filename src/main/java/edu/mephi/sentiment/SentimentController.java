package edu.mephi.sentiment;

import java.util.Locale;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SentimentController {
    @GetMapping("/api/sentiment")
    public Map<String, String> sentiment(@RequestParam("text") String text) {
        int score = 0;
        for (String word : text.toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) {
            score += switch (word) {
                case "hello", "good", "great" -> 1;
                case "bad", "awful" -> -1;
                default -> 0;
            };
        }

        String label = switch (Integer.signum(score)) {
            case 1 -> "positive";
            case -1 -> "negative";
            default -> "neutral";
        };
        return Map.of("sentiment", label);
    }
}
