package com.premisave.auth.idverify;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Looks for traces of editing programs left in the picture file (Photoshop, GIMP, Canva and the like).
 *
 * This is deliberately modest. A picture saved by an editor usually says so in its metadata, and honest camera photos
 * never do, so a trace is a good reason to ask for a fresh photo. The absence of a trace proves nothing, because a
 * careful forger can strip it. Pixel level analysis (error level analysis) was tried on test pictures and did not tell
 * an edited number from an honest one reliably, so it is not used: a check that cannot detect is worse than none.
 * What actually stands in the way of a changed document is that the name, the number, the machine readable lines and the
 * expiry date have to agree with each other and with the profile, and that one document opens one account only.
 */
final class TamperAnalysis {

    private static final List<String> EDITORS = List.of(
            "photoshop", "gimp", "canva", "snapseed", "picsart", "pixlr", "paint.net", "photopea", "affinity photo",
            "lightroom", "facetune", "fotor", "befunky", "ibis paint", "coreldraw", "krita", "pixelmator",
            "adobe illustrator", "microsoft office", "wps office", "libreoffice");

    private TamperAnalysis() {
    }

    /** Names of editing programs found in the picture's metadata. Empty when the file is clean or has no metadata. */
    static List<String> editorTraces(byte[] data) {
        int len = Math.min(data.length, 262_144);
        String head = new String(data, 0, len, StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
        List<String> found = new ArrayList<>();
        for (String editor : EDITORS) {
            if (head.contains(editor)) {
                found.add(editor);
            }
        }
        return found;
    }
}
