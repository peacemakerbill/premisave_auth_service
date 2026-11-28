package com.premisave.auth.idverify;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;

/** Reads the printed text of a picture. The only implementation runs Tesseract; a test can supply its own. */
interface OcrEngine {

    /** True when the engine can run right now. */
    boolean available();

    /** What is installed: used at startup and for the health answer. A test engine needs no more than this default. */
    default Diagnosis diagnose() {
        return new Diagnosis(available(), "", List.of(), List.of());
    }

    /**
     * @param installed        the program ran
     * @param version          its first line of output, for the log
     * @param languages        the language packs it reports
     * @param missingLanguages languages asked for in settings that are not installed
     */
    record Diagnosis(boolean installed, String version, List<String> languages, List<String> missingLanguages) {

        /** Ready to read documents: the program runs and every language asked for is there. */
        public boolean ready() {
            return installed && missingLanguages.isEmpty();
        }
    }

    /** The lines of text found, in reading order, from one or more passes. Throws IOException if the engine fails. */
    List<String> read(BufferedImage image) throws IOException;
}
