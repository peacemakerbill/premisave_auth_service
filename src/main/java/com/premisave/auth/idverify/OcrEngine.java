package com.premisave.auth.idverify;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;

/** Reads the printed text of a picture. The only implementation runs Tesseract; a test can supply its own. */
interface OcrEngine {

    /** True when the engine can run right now. */
    boolean available();

    /** The lines of text found, in reading order, from one or more passes. Throws IOException if the engine fails. */
    List<String> read(BufferedImage image) throws IOException;
}
