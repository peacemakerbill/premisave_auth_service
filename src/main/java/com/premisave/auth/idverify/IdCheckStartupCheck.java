package com.premisave.auth.idverify;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Looks for the text reader once when the service starts and says what it found. A missing reader never stops the
 * service: sign in and everything else keep working, and a document upload answers that checks are unavailable until
 * the reader is installed. The log names the exact command for this machine, so nobody has to find it out after
 * the first failed upload.
 */
@Slf4j
@Component
@Order(30)
class IdCheckStartupCheck implements ApplicationRunner {

    private final IdCheckStatus status;
    private final IdVerificationProperties props;

    IdCheckStartupCheck(IdCheckStatus status, IdVerificationProperties props) {
        this.status = status;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!props.isEnabled()) {
            log.info("Identity document checks are switched off (ID_VERIFICATION_ENABLED=false).");
            return;
        }
        status.refresh();
        OcrEngine.Diagnosis d = status.diagnosis();
        if (d.ready()) {
            log.info("Identity document checks ready: {} (languages: {})", d.version().isEmpty() ? props.getOcrCommand() : d.version(), props.getOcrLanguages());
            return;
        }
        if (!d.installed()) {
            log.warn("Identity document checks are NOT available: the text reader '{}' was not found. Profiles cannot be completed until it is installed. {}",
                    props.getOcrCommand(), OcrInstallHint.forThisMachine(props.getOcrCommand(), d.missingLanguages()));
            return;
        }
        log.warn("Identity document checks are NOT available: the text reader is installed but these languages are missing: {}. Installed: {}. {}",
                String.join(", ", d.missingLanguages()), String.join(", ", d.languages()),
                OcrInstallHint.forThisMachine(props.getOcrCommand(), d.missingLanguages()));
    }
}
