package com.premisave.auth.idverify;

import com.premisave.auth.enums.IdType;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes sense of the text read from a document photo: which words say what kind of document it is, which numbers could
 * be the document number, what the expiry date is, and whether a person's name is on it. Nothing here is specific to a
 * country: labels are matched in several widely used languages, and names and numbers are compared loosely enough to
 * survive the small mistakes any text reader makes.
 */
final class IdTextParser {

    private static final Pattern TOKEN = Pattern.compile("[A-Z0-9][A-Z0-9/\\-]{4,19}");
    private static final Pattern NUMBER_LABEL = Pattern.compile(
            "(\\bNO\\b|\\bNO\\.|\\bN°|№|\\bNUMBER\\b|\\bNUMERO\\b|\\bNUM\\b|\\bNAMBA\\b|\\bNIN\\b|\\bID\\b|\\bDL\\b|\\bNR\\b|\\bNUMMER\\b|\\bLICEN[CS]E\\b.*\\bNO\\b|\\bSERIAL\\b)");
    private static final Pattern NOT_A_NUMBER_LINE = Pattern.compile(
            "(BIRTH|\\bDOB\\b|NAISSANCE|NACIMIENTO|GEBURT|EXPIR|VALID|ISSUE|\\bDATE\\b|\\bSEX\\b|\\bGENDER\\b|PHONE|TEL\\b)");
    private static final Pattern EXPIRY_LABEL = Pattern.compile(
            "(EXPIR|\\bEXP\\b|VALID|UNTIL|\\bTO\\b|VALIDITY|EXPIRATION|CADUC|ECHEANCE|GUELTIG|\\b4B\\b)");
    private static final Pattern DATE_DMY = Pattern.compile("\\b(\\d{1,2})\\s*[./\\-]\\s*(\\d{1,2})\\s*[./\\-]\\s*(\\d{4})\\b");
    private static final Pattern DATE_YMD = Pattern.compile("\\b(\\d{4})\\s*[./\\-]\\s*(\\d{1,2})\\s*[./\\-]\\s*(\\d{1,2})\\b");
    private static final Pattern DATE_WORD = Pattern.compile("\\b(\\d{1,2})\\s*[ \\-]?\\s*([A-Z]{3})[A-Z]*\\.?\\s*[ ,\\-]?\\s*(\\d{4})\\b");
    private static final List<String> MONTHS = List.of("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC");

    private static final Map<IdType, List<String>> HINTS = Map.of(
            IdType.DRIVING_LICENCE, List.of("DRIVING", "LICENCE", "LICENSE", "PERMIS DE CONDUIRE", "FUHRERSCHEIN", "FAHRERLAUBNIS",
                    "LICENCIA DE CONDUCIR", "PATENTE", "RIJBEWIJS", "LESENI", "CONDUCIR", "NTSA"),
            IdType.PASSPORT, List.of("PASSPORT", "PASSEPORT", "PASAPORTE", "REISEPASS", "PASSAPORTO"),
            IdType.NATIONAL_ID, List.of("IDENTITY", "IDENTIFICATION", "IDENTITE", "IDENTIDAD", "IDENTIDADE", "KITAMBULISHO",
                    "PERSONALAUSWEIS", "CARTE NATIONALE", "NATIONAL ID", "CEDULA", "CITIZEN"),
            IdType.RESIDENCE_PERMIT, List.of("RESIDENCE", "RESIDENT", "RESIDENCIA", "SEJOUR", "AUFENTHALT"));

    private IdTextParser() {
    }

    record Parsed(Mrz.Result mrz, List<String> labelledNumbers, List<String> otherNumbers, List<LocalDate> expiryDates,
                  Set<IdType> hintedTypes, int readableWords) {
    }

    static Parsed parse(List<String> rawLines, LocalDate today) {
        List<String> lines = new ArrayList<>();
        for (String raw : rawLines) {
            String line = fold(raw);
            if (!line.isBlank()) {
                lines.add(line);
            }
        }
        Mrz.Result mrz = Mrz.find(rawLines, today);

        Set<String> labelled = new LinkedHashSet<>();
        Set<String> other = new LinkedHashSet<>();
        List<LocalDate> expiry = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (isMrzLike(line)) {
                continue;
            }
            boolean skip = NOT_A_NUMBER_LINE.matcher(line).find();
            boolean label = NUMBER_LABEL.matcher(line).find();
            if (!skip) {
                List<String> here = tokens(line);
                if (label) {
                    labelled.addAll(here);
                    // The value is often printed on the line under its label.
                    if (here.isEmpty() && i + 1 < lines.size() && !isMrzLike(lines.get(i + 1))) {
                        labelled.addAll(tokens(lines.get(i + 1)));
                    }
                } else {
                    other.addAll(here);
                }
            }
            if (EXPIRY_LABEL.matcher(line).find()) {
                expiry.addAll(dates(line));
                if (i + 1 < lines.size()) {
                    expiry.addAll(dates(lines.get(i + 1)));
                }
            }
        }
        other.removeAll(labelled);

        Set<IdType> hinted = EnumSet.noneOf(IdType.class);
        String all = String.join(" ", lines);
        for (Map.Entry<IdType, List<String>> e : HINTS.entrySet()) {
            for (String word : e.getValue()) {
                if (all.contains(word)) {
                    hinted.add(e.getKey());
                    break;
                }
            }
        }
        if (mrz.found() && !lines.isEmpty() && all.contains("P<")) {
            hinted.add(IdType.PASSPORT);
        }
        return new Parsed(mrz, new ArrayList<>(labelled), new ArrayList<>(other), expiry, hinted, readableWords(lines));
    }

    /** True when the picture shows words of a different kind of document than the one chosen. */
    static boolean contradicts(Set<IdType> hinted, IdType chosen) {
        return !hinted.isEmpty() && !hinted.contains(chosen);
    }

    // ------------------------------------------------------------------- names

    /** Whether every part of the name is on the document, allowing for one or two misread letters in longer words. */
    static boolean containsName(List<String> rawLines, String first, String last) {
        List<String> words = new ArrayList<>();
        for (String raw : rawLines) {
            for (String w : fold(raw).split("[^A-Z]+")) {
                if (w.length() >= 2) {
                    words.add(w);
                }
            }
        }
        return partOn(words, firstWord(first)) && partOn(words, lastWord(last));
    }

    private static String firstWord(String name) {
        String[] parts = lettersOnly(name).split("\\s+");
        return parts.length == 0 ? "" : parts[0];
    }

    private static String lastWord(String name) {
        String[] parts = lettersOnly(name).split("\\s+");
        return parts.length == 0 ? "" : parts[parts.length - 1];
    }

    private static String lettersOnly(String name) {
        return fold(name == null ? "" : name).replaceAll("[^A-Z]+", " ").trim();
    }

    private static boolean partOn(List<String> words, String part) {
        if (part.length() < 2) {
            return false;
        }
        int tolerance = part.length() <= 3 ? 0 : part.length() <= 7 ? 1 : 2;
        for (String w : words) {
            if (Math.abs(w.length() - part.length()) <= tolerance && distance(w, part) <= tolerance) {
                return true;
            }
            // A line of text run together by the reader, for example "KAMAUJOHN".
            if (part.length() >= 4 && w.length() > part.length() && w.contains(part)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a name from the machine readable zone is the same person as the profile, in either order. */
    static boolean sameName(String zoneSurname, String zoneGiven, String first, String last) {
        List<String> words = new ArrayList<>();
        for (String w : (fold(zoneSurname) + " " + fold(zoneGiven)).split("[^A-Z]+")) {
            if (w.length() >= 2) {
                words.add(w);
            }
        }
        return partOn(words, firstWord(first)) && partOn(words, lastWord(last));
    }

    // ----------------------------------------------------------------- numbers

    /** Upper case letters and digits only. */
    static String normalize(String number) {
        return number == null ? "" : fold(number).replaceAll("[^A-Z0-9]", "");
    }

    /** Equal after normalizing, or equal once look-alike characters (O and 0, I and 1 and so on) are treated as the same. */
    static boolean sameNumber(String a, String b) {
        String x = normalize(a);
        String y = normalize(b);
        if (x.isEmpty() || y.isEmpty()) {
            return false;
        }
        return x.equals(y) || lookAlike(x).equals(lookAlike(y));
    }

    private static String lookAlike(String s) {
        return s.replace('O', '0').replace('Q', '0').replace('D', '0').replace('I', '1').replace('L', '1')
                .replace('Z', '2').replace('S', '5').replace('G', '6').replace('B', '8');
    }

    /** Shows only the last four characters, for example "****5678". */
    static String mask(String number) {
        String n = number == null ? "" : number.trim();
        if (n.length() <= 4) {
            return "****";
        }
        return "*".repeat(Math.min(6, n.length() - 4)) + n.substring(n.length() - 4);
    }

    // ------------------------------------------------------------------- dates

    /** True when every reading of every expiry date found is already in the past. False when there is no date. */
    static boolean expired(List<LocalDate> dates, LocalDate today) {
        return !dates.isEmpty() && dates.stream().noneMatch(d -> !d.isBefore(today));
    }

    static List<LocalDate> dates(String line) {
        List<LocalDate> out = new ArrayList<>();
        Matcher m = DATE_YMD.matcher(line);
        while (m.find()) {
            add(out, Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
        }
        m = DATE_DMY.matcher(line);
        while (m.find()) {
            int a = Integer.parseInt(m.group(1));
            int b = Integer.parseInt(m.group(2));
            int y = Integer.parseInt(m.group(3));
            // Day first is the usual order, but a first number above 12 or a second above 12 settles it.
            // When it cannot be settled both readings are kept.
            if (a > 12) {
                add(out, y, b, a);
            } else if (b > 12) {
                add(out, y, a, b);
            } else {
                add(out, y, b, a);
                add(out, y, a, b);
            }
        }
        m = DATE_WORD.matcher(line);
        while (m.find()) {
            int month = MONTHS.indexOf(m.group(2)) + 1;
            if (month > 0) {
                add(out, Integer.parseInt(m.group(3)), month, Integer.parseInt(m.group(1)));
            }
        }
        return out;
    }

    private static void add(List<LocalDate> out, int year, int month, int day) {
        try {
            out.add(LocalDate.of(year, month, day));
        } catch (RuntimeException ignored) {
            // Not a real date, for example a misread digit.
        }
    }

    // ---------------------------------------------------------------- internals

    private static List<String> tokens(String line) {
        List<String> out = new ArrayList<>();
        Matcher m = TOKEN.matcher(line);
        while (m.find()) {
            String t = m.group();
            long digits = t.chars().filter(Character::isDigit).count();
            if (digits >= 5 && digits * 2 >= t.length() && !looksLikeDate(t)) {
                out.add(t);
            }
        }
        return out;
    }

    private static boolean looksLikeDate(String token) {
        return token.matches("\\d{1,2}[/\\-]\\d{1,2}[/\\-]\\d{2,4}") || token.matches("\\d{4}[/\\-]\\d{1,2}[/\\-]\\d{1,2}");
    }

    private static boolean isMrzLike(String line) {
        String c = Mrz.clean(line);
        return c.length() >= 28 && c.chars().filter(ch -> ch == '<').count() >= 2;
    }

    private static int readableWords(List<String> lines) {
        int n = 0;
        for (String line : lines) {
            for (String w : line.split("[^A-Z0-9]+")) {
                if (w.length() >= 3) {
                    n++;
                }
            }
        }
        return n;
    }

    /** Upper case, accents removed. */
    static String fold(String s) {
        if (s == null) {
            return "";
        }
        String d = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return d.toUpperCase(Locale.ROOT).trim();
    }

    /** Edit distance between two short words. */
    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
