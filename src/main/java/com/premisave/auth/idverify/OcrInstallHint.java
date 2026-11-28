package com.premisave.auth.idverify;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * The command that installs the text reader on the machine the service is running on, so the log says exactly what to
 * type instead of "install Tesseract". Only used to build a log line; nothing is ever run from it.
 */
final class OcrInstallHint {

    private OcrInstallHint() {
    }

    /** Hint for this machine. {@code missingLanguages} are language codes that are not installed yet. */
    static String forThisMachine(String command, List<String> missingLanguages) {
        return build(System.getProperty("os.name", ""), readOsRelease(), command, missingLanguages);
    }

    static String build(String osName, String osRelease, String command, List<String> missingLanguages) {
        String os = osName.toLowerCase(Locale.ROOT);
        String langs = missingLanguages.isEmpty() ? "" : " Language packs missing: " + String.join(", ", missingLanguages) + ".";
        String docker = " Or run the service with Docker (docker compose up --build), whose image already has it.";
        if (os.contains("win")) {
            return "On Windows: winget install UB-Mannheim.TesseractOCR, then set ID_VERIFICATION_OCR_COMMAND to the full path of"
                    + " tesseract.exe (usually C:\\Program Files\\Tesseract-OCR\\tesseract.exe). Extra languages are chosen in the installer."
                    + langs + docker;
        }
        if (os.contains("mac")) {
            return "On macOS: brew install tesseract" + (missingLanguages.isEmpty() ? "" : " tesseract-lang") + "." + langs + docker;
        }
        String id = osRelease.toLowerCase(Locale.ROOT);
        String packs = packs(missingLanguages, id);
        if (id.contains("alpine")) {
            return "On Alpine: apk add tesseract-ocr" + packs + "." + langs + docker;
        }
        if (id.contains("fedora") || id.contains("rhel") || id.contains("centos") || id.contains("rocky") || id.contains("almalinux")) {
            return "On Fedora or Red Hat: sudo dnf install tesseract" + packs + "." + langs + docker;
        }
        if (id.contains("arch") || id.contains("manjaro")) {
            return "On Arch: sudo pacman -S tesseract" + packs + "." + langs + docker;
        }
        if (id.contains("suse")) {
            return "On openSUSE: sudo zypper install tesseract-ocr" + packs + "." + langs + docker;
        }
        // Debian, Ubuntu, Kali, Mint and anything unknown: apt is the most common.
        return "On Debian, Ubuntu or Kali: sudo apt install tesseract-ocr" + packs + "." + langs + docker;
    }

    private static String packs(List<String> missing, String osRelease) {
        StringBuilder sb = new StringBuilder();
        for (String code : missing) {
            sb.append(' ');
            if (osRelease.contains("alpine")) {
                sb.append("tesseract-ocr-data-").append(code);
            } else if (osRelease.contains("fedora") || osRelease.contains("rhel") || osRelease.contains("centos")
                    || osRelease.contains("rocky") || osRelease.contains("almalinux")) {
                sb.append("tesseract-langpack-").append(code);
            } else if (osRelease.contains("arch") || osRelease.contains("manjaro")) {
                sb.append("tesseract-data-").append(code);
            } else if (osRelease.contains("suse")) {
                sb.append("tesseract-ocr-traineddata-").append(code);
            } else {
                sb.append("tesseract-ocr-").append(code);
            }
        }
        return sb.toString();
    }

    private static String readOsRelease() {
        try {
            Path file = Path.of("/etc/os-release");
            return Files.isReadable(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }
}
