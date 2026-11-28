package com.premisave.auth.idverify;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Reads the machine readable zone printed on passports, many national ID cards, residence permits and some driving
 * licences (ICAO 9303: TD1 is 3 lines of 30 characters, TD2 is 2 of 36, TD3 is 2 of 44). Each important field carries a
 * check digit, so a number that was changed by hand, or read wrongly, fails the arithmetic. This is the strongest
 * check available for documents that have the zone, and it works the same in every country.
 */
final class Mrz {

    /**
     * The middle line of a three line zone: birth date and its check digit, sex, expiry and its check digit, then the
     * nationality. It often has no filler sign at all, so it cannot be recognised by its fillers like the other lines.
     */
    private static final Pattern TD1_MIDDLE = Pattern.compile("^[0-9OQDILZSGB]{7}[MFX<][0-9OQDILZSGB]{7}[A-Z<]{3}.*");

    private Mrz() {
    }

    record Data(String format, String documentNumber, String surname, String givenNames, LocalDate expiry, LocalDate birth) {
    }

    /** found: lines that look like a zone were seen. data: present only when every check digit that matters added up. */
    record Result(boolean found, Optional<Data> data) {
        static Result none() {
            return new Result(false, Optional.empty());
        }
    }

    static Result find(List<String> ocrLines, LocalDate today) {
        List<String> lines = new ArrayList<>();
        for (String raw : ocrLines) {
            String c = clean(raw);
            if (c.length() >= 28 && c.length() <= 48 && (countOf(c, '<') >= 2 || TD1_MIDDLE.matcher(c).matches())) {
                lines.add(c);
            }
        }
        boolean found = false;
        for (int i = 0; i < lines.size(); i++) {
            // TD1: three lines in a row.
            if (i + 2 < lines.size() && near(lines.get(i), 30) && near(lines.get(i + 1), 30) && near(lines.get(i + 2), 30)) {
                found = true;
                Optional<Data> d = td1(fit(lines.get(i), 30), fit(lines.get(i + 1), 30), fit(lines.get(i + 2), 30), today);
                if (d.isPresent()) {
                    return new Result(true, d);
                }
            }
            if (i + 1 < lines.size()) {
                String a = lines.get(i);
                String b = lines.get(i + 1);
                if (near(a, 44) && near(b, 44)) {
                    found = true;
                    Optional<Data> d = td3(fit(a, 44), fit(b, 44), today);
                    if (d.isPresent()) {
                        return new Result(true, d);
                    }
                } else if (near(a, 36) && near(b, 36)) {
                    found = true;
                    Optional<Data> d = td2(fit(a, 36), fit(b, 36), today);
                    if (d.isPresent()) {
                        return new Result(true, d);
                    }
                }
            }
        }
        return new Result(found, Optional.empty());
    }

    // ------------------------------------------------------------------ formats

    private static Optional<Data> td3(String l1, String l2, LocalDate today) {
        String number = l2.substring(0, 9);
        if (!ok(l2.substring(0, 9), l2.charAt(9))
                || !ok(l2.substring(13, 19), l2.charAt(19))
                || !ok(l2.substring(21, 27), l2.charAt(27))) {
            return Optional.empty();
        }
        String composite = l2.substring(0, 10) + l2.substring(13, 20) + l2.substring(21, 43);
        if (!ok(composite, l2.charAt(43))) {
            return Optional.empty();
        }
        String[] names = names(l1.substring(5));
        return Optional.of(new Data("TD3", strip(number), names[0], names[1], expiry(l2.substring(21, 27), today), birth(l2.substring(13, 19), today)));
    }

    private static Optional<Data> td2(String l1, String l2, LocalDate today) {
        String number = l2.substring(0, 9);
        if (!ok(l2.substring(0, 9), l2.charAt(9))
                || !ok(l2.substring(13, 19), l2.charAt(19))
                || !ok(l2.substring(21, 27), l2.charAt(27))) {
            return Optional.empty();
        }
        String composite = l2.substring(0, 10) + l2.substring(13, 20) + l2.substring(21, 35);
        if (!ok(composite, l2.charAt(35))) {
            return Optional.empty();
        }
        String[] names = names(l1.substring(5));
        return Optional.of(new Data("TD2", strip(number), names[0], names[1], expiry(l2.substring(21, 27), today), birth(l2.substring(13, 19), today)));
    }

    private static Optional<Data> td1(String l1, String l2, String l3, LocalDate today) {
        String number = l1.substring(5, 14);
        if (!ok(number, l1.charAt(14))
                || !ok(l2.substring(0, 6), l2.charAt(6))
                || !ok(l2.substring(8, 14), l2.charAt(14))) {
            return Optional.empty();
        }
        String composite = l1.substring(5, 30) + l2.substring(0, 7) + l2.substring(8, 15) + l2.substring(18, 29);
        if (!ok(composite, l2.charAt(29))) {
            return Optional.empty();
        }
        String[] names = names(l3);
        return Optional.of(new Data("TD1", strip(number), names[0], names[1], expiry(l2.substring(8, 14), today), birth(l2.substring(0, 6), today)));
    }

    // ------------------------------------------------------------------ pieces

    /** The check digit of the ICAO scheme: weights 7, 3, 1 repeating; digits count as themselves, letters as 10 to 35, filler as 0. */
    static int checkDigit(String field) {
        int[] weights = {7, 3, 1};
        int sum = 0;
        for (int i = 0; i < field.length(); i++) {
            char c = field.charAt(i);
            int v;
            if (c >= '0' && c <= '9') {
                v = c - '0';
            } else if (c >= 'A' && c <= 'Z') {
                v = c - 'A' + 10;
            } else {
                v = 0;
            }
            sum += v * weights[i % 3];
        }
        return sum % 10;
    }

    /** True when the digit after the field is its check digit. Reading mistakes between look-alike characters in the digit are forgiven. */
    private static boolean ok(String field, char digit) {
        int d = digitOf(digit);
        return d >= 0 && checkDigit(field) == d;
    }

    private static int digitOf(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        return switch (c) {
            case 'O', 'Q', 'D' -> 0;
            case 'I', 'L' -> 1;
            case 'Z' -> 2;
            case 'S' -> 5;
            case 'G' -> 6;
            case 'B' -> 8;
            case '<' -> 0;
            default -> -1;
        };
    }

    private static String[] names(String field) {
        String f = field;
        int split = f.indexOf("<<");
        String surname = split < 0 ? f : f.substring(0, split);
        String given = split < 0 ? "" : f.substring(split + 2);
        // Given names are separated by single fillers; a double filler ends the field, and whatever follows is padding or misread noise.
        int end = given.indexOf("<<");
        if (end >= 0) {
            given = given.substring(0, end);
        }
        return new String[] {surname.replace('<', ' ').trim(), given.replace('<', ' ').trim()};
    }

    private static LocalDate expiry(String yymmdd, LocalDate today) {
        return date(yymmdd, true, today);
    }

    private static LocalDate birth(String yymmdd, LocalDate today) {
        return date(yymmdd, false, today);
    }

    private static LocalDate date(String yymmdd, boolean future, LocalDate today) {
        try {
            int yy = number(yymmdd.substring(0, 2));
            int mm = number(yymmdd.substring(2, 4));
            int dd = number(yymmdd.substring(4, 6));
            int century = today.getYear() / 100 * 100;
            int year = century + yy;
            if (future) {
                // An expiry is at most about 20 years ahead.
                if (year > today.getYear() + 25) {
                    year -= 100;
                }
            } else if (year > today.getYear()) {
                year -= 100;
            }
            return LocalDate.of(year, mm, dd);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int number(String two) {
        StringBuilder b = new StringBuilder();
        for (char c : two.toCharArray()) {
            int d = digitOf(c);
            if (d < 0) {
                throw new IllegalArgumentException();
            }
            b.append(d);
        }
        return Integer.parseInt(b.toString());
    }

    /** Upper case, with the characters OCR confuses with the filler mapped back to it, and everything else dropped. */
    static String clean(String raw) {
        StringBuilder b = new StringBuilder();
        for (char c : raw.toUpperCase().toCharArray()) {
            if (c == '«' || c == '‹' || c == '〈' || c == '《' || c == '＜') {
                b.append('<');
            } else if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '<') {
                b.append(c);
            }
        }
        return b.toString();
    }

    private static boolean near(String line, int length) {
        return Math.abs(line.length() - length) <= 2;
    }

    private static String fit(String line, int length) {
        if (line.length() >= length) {
            return line.substring(0, length);
        }
        return line + "<".repeat(length - line.length());
    }

    private static int countOf(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == c) {
                n++;
            }
        }
        return n;
    }

    private static String strip(String documentNumber) {
        return documentNumber.replace("<", "");
    }
}
