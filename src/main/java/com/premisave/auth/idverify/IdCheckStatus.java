package com.premisave.auth.idverify;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Whether document checks can run on this machine right now, for the startup log and the health answer. The text
 * reader is re-tested at most once a minute, so asking often costs nothing.
 */
@Component
public class IdCheckStatus {

    private static final long CACHE_MS = 60_000L;

    private final OcrEngine ocr;
    private final IdVerificationProperties props;
    private volatile long checkedAt;
    private volatile OcrEngine.Diagnosis last = new OcrEngine.Diagnosis(false, "", List.of(), List.of());

    IdCheckStatus(OcrEngine ocr, IdVerificationProperties props) {
        this.ocr = ocr;
        this.props = props;
    }

    /** True when checks are switched on and the text reader is installed with every language asked for. */
    public boolean ready() {
        return props.isEnabled() && diagnosis().ready();
    }

    public boolean enabled() {
        return props.isEnabled();
    }

    OcrEngine.Diagnosis diagnosis() {
        long now = System.currentTimeMillis();
        if (now - checkedAt >= CACHE_MS) {
            last = ocr.diagnose();
            checkedAt = now;
        }
        return last;
    }

    /** Forces the next call to look again, for the startup check. */
    void refresh() {
        checkedAt = 0L;
    }
}
