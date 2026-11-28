package com.premisave.auth.idverify;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Everything under id-verification.* in application.yml (ID_VERIFICATION_* variables). Every value has a default, so a
 * missing variable never stops the service from starting. Read once at startup.
 */
@Data
@ConfigurationProperties(prefix = "id-verification")
public class IdVerificationProperties {

    /** Turns the whole check off. People then cannot complete their profile, so leave it on. */
    private boolean enabled = true;

    /** The Tesseract program that reads the text. Install it on the server (apt install tesseract-ocr). */
    private String ocrCommand = "tesseract";

    /** Tesseract language codes joined with a plus, for example eng+fra+swa. Each needs its traineddata file installed. */
    private String ocrLanguages = "eng";

    private int ocrTimeoutSeconds = 25;

    /** How many documents are read at the same moment. Reading is heavy, so extra requests wait briefly and then get a busy answer. */
    private int maxParallelChecks = 2;

    /** Biggest accepted picture, in megabytes. */
    private int maxFileSizeMb = 8;

    /** Refuses pictures with more pixels than this, so a small file cannot unpack into gigabytes. */
    private long maxPixels = 60_000_000L;

    /** The shorter side of the picture must be at least this many pixels, or the print is too small to read. Used only when the document cannot be found in the picture. */
    private int minShortSide = 700;

    /** Cut the document out of the photo, stand it upright and straighten it before checking and reading. Turn off only to compare. */
    private boolean autoCrop = true;

    /** With the document cut out, its longer side must be at least this many pixels (a card at 600 pixels across reads reliably). */
    private int minCardLongSide = 600;

    /** Variance of the Laplacian on a picture scaled to 1000 pixels wide. Blurred pictures fall far below this. */
    private double minSharpness = 60.0;

    /** Average brightness (0 to 255) must sit between these two. */
    private double minBrightness = 45.0;
    private double maxBrightness = 235.0;

    /** Spread of brightness. A washed out or flat picture falls below this. */
    private double minContrast = 28.0;

    /** How many accounts may be verified with the same document. An administrator can change it in the app settings. */
    private int maxAccountsPerDocument = 3;

    /** Failed or unfinished tries one account may make in 24 hours. */
    private int maxAttemptsPerDay = 8;

    /** Fewest readable words a document photo must give. */
    private int minReadableWords = 8;
}
