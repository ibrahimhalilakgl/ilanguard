package com.ilanguard.aiagent.requirements;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Gereksinim dokümanının ({@code docs/gereksinimler.md}) ajan tarafından okunan hâli.
 *
 * <p>Dokümanın tamamı dil modeline olduğu gibi verilir. Buradaki ayrıştırma, modelin yanıtını
 * <b>kodla denetleyebilmek</b> içindir: hangi gereksinim kimlikleri var, hangi bulgu kodları,
 * ilan durumları ve hata kodları geçerli? Model bu listelerde olmayan bir değer üretirse yanıt reddedilir.
 */
public final class RequirementsDocument {

    private static final Pattern REQUIREMENT_ID = Pattern.compile("[A-Z]\\d+(\\.\\d+)?");
    private static final Pattern HTTP_STATUS_CELL = Pattern.compile("`\\d{3}`");
    private static final Pattern CODE = Pattern.compile("`([A-Z][A-Z0-9_]{2,})`");
    private static final Pattern REQUIREMENT_TAG = Pattern.compile("(?<![A-Za-z0-9.])([A-Z]\\d+(?:\\.\\d+)?)(?![A-Za-z0-9])");

    private final String markdown;
    private final List<Requirement> requirements;
    private final Set<String> findingCodes;
    private final Set<String> listingStatuses;
    private final Set<String> errorCodes;

    private RequirementsDocument(String markdown, List<Requirement> requirements, Set<String> findingCodes,
                                 Set<String> listingStatuses, Set<String> errorCodes) {
        this.markdown = markdown;
        this.requirements = List.copyOf(requirements);
        this.findingCodes = Set.copyOf(findingCodes);
        this.listingStatuses = Set.copyOf(listingStatuses);
        this.errorCodes = Set.copyOf(errorCodes);
    }

    public static RequirementsDocument read(Path file) {
        try {
            return parse(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("Gereksinim dokümanı okunamadı: " + file, e);
        }
    }

    /**
     * Kimliği olan kurallar, ilk hücresi kimlik olan tablo satırlarıdır ({@code | K3.2 | ... |}).
     * Bulgu kodları K satırlarından, ilan durumları D satırlarından, hata kodları ilk hücresi
     * HTTP durum kodu olan satırlardan toplanır.
     */
    public static RequirementsDocument parse(String markdown) {
        List<Requirement> requirements = new ArrayList<>();
        Set<String> findingCodes = new LinkedHashSet<>();
        Set<String> listingStatuses = new LinkedHashSet<>();
        Set<String> errorCodes = new LinkedHashSet<>();

        String section = "";
        for (String line : markdown.lines().toList()) {
            String trimmed = line.strip();
            if (trimmed.startsWith("#")) {
                section = trimmed.replaceFirst("^#+\\s*", "");
                continue;
            }
            if (!trimmed.startsWith("|")) {
                continue;
            }
            List<String> cells = cells(trimmed);
            if (cells.isEmpty()) {
                continue;
            }
            String first = cells.getFirst();
            if (REQUIREMENT_ID.matcher(first).matches()) {
                String text = cells.stream().skip(1).filter(cell -> !cell.isBlank()).collect(Collectors.joining(" — "));
                requirements.add(new Requirement(first, section, text));
                if (first.startsWith("K")) {
                    findingCodes.addAll(codesIn(text));
                } else if (first.startsWith("D")) {
                    listingStatuses.addAll(codesIn(text));
                }
            } else if (HTTP_STATUS_CELL.matcher(first).matches() && cells.size() > 1) {
                errorCodes.addAll(codesIn(cells.get(1)));
            }
        }
        return new RequirementsDocument(markdown, requirements, findingCodes, listingStatuses, errorCodes);
    }

    private static List<String> cells(String tableRow) {
        String inner = tableRow.substring(1, tableRow.endsWith("|") ? tableRow.length() - 1 : tableRow.length());
        return Arrays.stream(inner.split("(?<!\\\\)\\|")).map(String::strip).toList();
    }

    private static List<String> codesIn(String text) {
        List<String> codes = new ArrayList<>();
        Matcher matcher = CODE.matcher(text);
        while (matcher.find()) {
            codes.add(matcher.group(1));
        }
        return codes;
    }

    public String markdown() {
        return markdown;
    }

    public List<Requirement> requirements() {
        return requirements;
    }

    public List<String> ids() {
        return requirements.stream().map(Requirement::id).toList();
    }

    public boolean has(String requirementId) {
        return requirements.stream().anyMatch(requirement -> requirement.id().equals(requirementId));
    }

    public Set<String> findingCodes() {
        return findingCodes;
    }

    public Set<String> listingStatuses() {
        return listingStatuses;
    }

    public Set<String> errorCodes() {
        return errorCodes;
    }

    /**
     * Bir metinde (ör. test adında) geçen gereksinim kimliklerini bulur ve dokümandaki kurallara açar:
     * {@code "K3: ..."} K3.1, K3.2 ve K3.3'ü; {@code "K2.4–K2.5"} bu ikisini; {@code "R1/W1"} ikisini de verir.
     * Dokümanda karşılığı olmayan etiketler yok sayılır.
     */
    public Set<String> requirementsTaggedIn(String text) {
        Set<String> result = new LinkedHashSet<>();
        Matcher matcher = REQUIREMENT_TAG.matcher(text);
        while (matcher.find()) {
            String tag = matcher.group(1);
            for (Requirement requirement : requirements) {
                if (requirement.id().equals(tag) || requirement.id().startsWith(tag + ".")) {
                    result.add(requirement.id());
                }
            }
        }
        return result;
    }
}
