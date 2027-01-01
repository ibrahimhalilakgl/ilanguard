package com.ilanguard.aiagent.scenario;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * İstek gövdesindeki {@code {repeat:X:N}} kalıbını açar: {@code X} karakterini {@code N} kez yineler.
 *
 * <p>Dil modelleri karakter saymada güvenilir değildir: "tam 120 karakterlik başlık" isterken 121 karakter
 * yazabilir ve uygulama doğru davrandığı hâlde senaryo geçemez. Bu kalıpla model uzunluğu sayı olarak yazar,
 * metni çalıştırıcı üretir; uzunluk sınırı senaryoları böylece kesinleşir.
 */
public final class BodyTemplate {

    /** Tek bir kalıbın üretebileceği en uzun metin. */
    public static final int MAX_REPEAT = 200_000;

    private static final Pattern REPEAT = Pattern.compile("\\{repeat:([^{}:\\\\\"]):(\\d{1,9})}");
    private static final Pattern ANY_REPEAT = Pattern.compile("\\{repeat:[^}]*}");

    private BodyTemplate() {
    }

    /** Kalıpları açılmış gövde; {@code null} gövde {@code null} kalır. */
    public static String expand(String body) {
        if (body == null || !body.contains("{repeat:")) {
            return body;
        }
        Matcher matcher = REPEAT.matcher(body);
        StringBuilder expanded = new StringBuilder();
        while (matcher.find()) {
            int count = Math.min(Integer.parseInt(matcher.group(2)), MAX_REPEAT);
            matcher.appendReplacement(expanded, Matcher.quoteReplacement(matcher.group(1).repeat(count)));
        }
        matcher.appendTail(expanded);
        return expanded.toString();
    }

    /** @return gövdedeki hatalı kalıplar için sorunlar; kalıp yoksa ya da hepsi geçerliyse boş liste */
    public static List<String> problems(String body) {
        List<String> problems = new ArrayList<>();
        if (body == null) {
            return problems;
        }
        Matcher any = ANY_REPEAT.matcher(body);
        while (any.find()) {
            Matcher valid = REPEAT.matcher(any.group());
            if (!valid.matches()) {
                problems.add("geçersiz yineleme kalıbı " + any.group() + "; biçim {repeat:X:N}, X tek bir karakter");
            } else if (Integer.parseInt(valid.group(2)) > MAX_REPEAT) {
                problems.add("yineleme sayısı en çok " + MAX_REPEAT + " olabilir: " + any.group());
            }
        }
        return problems;
    }
}
