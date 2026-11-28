package com.premisave.auth.idverify;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.RenderingHints;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Runs the Tesseract program on a prepared copy of the picture. The command and languages come from settings only;
 * nothing a person sends reaches the command line. The picture is written to a temporary file that is deleted at once.
 *
 * Two layouts are tried, because cards print short labelled fields (sparse text) while passports and licences also have
 * dense blocks. If the picture was taken sideways it is turned and tried again.
 */
@Slf4j
@Component
class TesseractOcr implements OcrEngine {

    private static final int TARGET_WIDTH = 2000;
    private static final long AVAILABILITY_CACHE_MS = 60_000L;

    /** Words that make a reading good enough to stop trying other ways up. */
    private static final int ENOUGH_WORDS = 10;

    /** Tesseract's own confidence (0 to 100) from which a word counts as read. */
    private static final double CONFIDENT_WORD = 70.0;

    private final IdVerificationProperties props;
    private volatile long checkedAt;
    private volatile boolean lastAvailable;

    TesseractOcr(IdVerificationProperties props) {
        this.props = props;
    }

    @Override
    public boolean available() {
        long now = System.currentTimeMillis();
        if (now - checkedAt < AVAILABILITY_CACHE_MS) {
            return lastAvailable;
        }
        boolean ok;
        try {
            Process p = new ProcessBuilder(props.getOcrCommand(), "--version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            ok = p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0;
            if (!ok) {
                p.destroyForcibly();
            }
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            ok = false;
        }
        if (!ok) {
            log.warn("The text reader '{}' is not available. ID document checks cannot run until it is installed.", props.getOcrCommand());
        }
        checkedAt = now;
        lastAvailable = ok;
        return ok;
    }

    @Override
    public Diagnosis diagnose() {
        String version = "";
        boolean installed = false;
        try {
            List<String> out = runQuick("--version");
            installed = out != null;
            if (installed && !out.isEmpty()) {
                version = out.get(0).trim();
            }
        } catch (IOException e) {
            installed = false;
        }
        List<String> languages = new ArrayList<>();
        if (installed) {
            try {
                List<String> out = runQuick("--list-langs");
                if (out != null) {
                    // The first line is a heading ("List of available languages ..."), then one code per line.
                    for (int i = 1; i < out.size(); i++) {
                        String code = out.get(i).trim();
                        if (!code.isEmpty()) {
                            languages.add(code);
                        }
                    }
                }
            } catch (IOException e) {
                // Version worked but the list did not: report what is known and let a real read show the cause.
            }
        }
        List<String> missing = new ArrayList<>();
        if (installed && !languages.isEmpty()) {
            for (String wanted : props.getOcrLanguages().split("\\+")) {
                String code = wanted.trim();
                if (!code.isEmpty() && !languages.contains(code)) {
                    missing.add(code);
                }
            }
        }
        return new Diagnosis(installed, version, languages, missing);
    }

    /** Runs the program with one option and returns its output lines, or null when it did not finish cleanly. */
    private List<String> runQuick(String option) throws IOException {
        Process p = new ProcessBuilder(props.getOcrCommand(), option).redirectErrorStream(true).start();
        List<String> lines = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                lines.add(line);
            }
        }
        try {
            if (!p.waitFor(5, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            return null;
        }
        return p.exitValue() == 0 ? lines : null;
    }

    @Override
    public List<String> read(BufferedImage image) throws IOException {
        BufferedImage best = prepare(image);
        Reading bestReading = run(best, "6");
        if (bestReading.confident() < ENOUGH_WORDS) {
            // Taken sideways or upside down? Try the other three ways up and keep the one the reader is surest of.
            BufferedImage upright = best;
            // A card cut out upright is far more likely to be upside down than sideways; a tall picture is the other way round.
            int[] turns = best.getWidth() >= best.getHeight() ? new int[] {2, 1, 3} : new int[] {1, 3, 2};
            for (int quarterTurns : turns) {
                BufferedImage turned = rotate(upright, quarterTurns);
                Reading reading = run(turned, "6");
                if (reading.confident() > bestReading.confident()) {
                    best = turned;
                    bestReading = reading;
                }
                if (bestReading.confident() >= ENOUGH_WORDS) {
                    break;
                }
            }
        }
        // The second layout finds the short labelled fields that the first one merges into blocks.
        Set<String> all = new LinkedHashSet<>(bestReading.lines());
        all.addAll(run(best, "11").lines());
        return new ArrayList<>(all);
    }

    /** What one run of the reader produced: the lines, and how many words it was sure of. Garbage from a wrong way up scores low. */
    record Reading(List<String> lines, int confident) {
    }

    private Reading run(BufferedImage image, String psm) throws IOException {
        Path file = Files.createTempFile("idcheck-", ".png");
        try {
            ImageIO.write(image, "png", file.toFile());
            ProcessBuilder builder = new ProcessBuilder(props.getOcrCommand(), file.toString(), "stdout", "-l", props.getOcrLanguages(), "--psm", psm, "tsv")
                    .redirectErrorStream(false);
            // Tesseract starts one thread per core by default. With several reads at once the threads fight over the cores
            // and each read gets far slower, so each read uses one thread. A value set on the server is left alone.
            builder.environment().putIfAbsent("OMP_THREAD_LIMIT", "1");
            Process p = builder.start();
            // Drain the error stream so a chatty program cannot block on a full pipe. Its first words go to the log only,
            // because the usual cause of a failed run is a language that is not installed, and the log should say so.
            StringBuilder errors = new StringBuilder();
            Thread drain = new Thread(() -> {
                try {
                    String text = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8).trim();
                    errors.append(text, 0, Math.min(text.length(), 300));
                } catch (IOException ignored) {
                    // The process is going away.
                }
            });
            drain.setDaemon(true);
            drain.start();
            List<String> rows = new ArrayList<>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    rows.add(line);
                }
            }
            try {
                if (!p.waitFor(props.getOcrTimeoutSeconds(), TimeUnit.SECONDS)) {
                    p.destroyForcibly();
                    throw new IOException("The text reader took too long.");
                }
            } catch (InterruptedException e) {
                p.destroyForcibly();
                Thread.currentThread().interrupt();
                throw new IOException("The text reader was interrupted.");
            }
            if (p.exitValue() != 0) {
                try {
                    drain.join(500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                throw new IOException("The text reader failed" + (errors.length() > 0 ? ": " + errors.toString().replaceAll("\\s+", " ") : "."));
            }
            return parseTsv(rows);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    /**
     * Rebuilds lines from Tesseract's tab separated output (level, page, block, paragraph, line, word, left, top, width,
     * height, confidence, text) and counts the words it is sure of.
     */
    static Reading parseTsv(List<String> rows) {
        Map<String, StringBuilder> lines = new LinkedHashMap<>();
        int confident = 0;
        for (String row : rows) {
            String[] c = row.split("\t", 12);
            if (c.length < 12 || !"5".equals(c[0])) {
                continue;
            }
            String text = c[11].trim();
            if (text.isEmpty()) {
                continue;
            }
            double conf;
            try {
                conf = Double.parseDouble(c[10]);
            } catch (NumberFormatException e) {
                continue;
            }
            if (conf >= CONFIDENT_WORD && text.length() >= 3) {
                confident++;
            }
            lines.computeIfAbsent(c[2] + "." + c[3] + "." + c[4], k -> new StringBuilder()).append(text).append(' ');
        }
        List<String> out = new ArrayList<>();
        for (StringBuilder sb : lines.values()) {
            String line = sb.toString().trim();
            if (!line.isEmpty()) {
                out.add(line);
            }
        }
        return new Reading(out, confident);
    }

    /** Grey, about 2000 pixels wide, with the brightness range stretched: what Tesseract reads best. */
    private static BufferedImage prepare(BufferedImage source) {
        int w = source.getWidth();
        int h = source.getHeight();
        double scale = (double) TARGET_WIDTH / Math.max(w, h);
        // Never shrink by much and never blow a small picture up more than three times.
        scale = Math.min(scale, 3.0);
        int tw = Math.max(1, (int) Math.round(w * scale));
        int th = Math.max(1, (int) Math.round(h * scale));
        BufferedImage grey = new BufferedImage(tw, th, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = grey.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(source, 0, 0, tw, th, null);
        } finally {
            g.dispose();
        }
        int[] hist = new int[256];
        int total = tw * th;
        for (int y = 0; y < th; y++) {
            for (int x = 0; x < tw; x++) {
                hist[grey.getRaster().getSample(x, y, 0)]++;
            }
        }
        int lo = percentile(hist, total, 0.01);
        int hi = percentile(hist, total, 0.99);
        if (hi - lo < 30) {
            return grey;
        }
        for (int y = 0; y < th; y++) {
            for (int x = 0; x < tw; x++) {
                int v = grey.getRaster().getSample(x, y, 0);
                int s = (int) Math.max(0, Math.min(255, (v - lo) * 255.0 / (hi - lo)));
                grey.getRaster().setSample(x, y, 0, s);
            }
        }
        return grey;
    }

    private static int percentile(int[] hist, int total, double p) {
        long target = (long) (total * p);
        long run = 0;
        for (int i = 0; i < hist.length; i++) {
            run += hist[i];
            if (run >= target) {
                return i;
            }
        }
        return 255;
    }

    private static BufferedImage rotate(BufferedImage src, int quarterTurns) {
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = quarterTurns % 2 == 1;
        BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = out.createGraphics();
        try {
            g.translate(out.getWidth() / 2.0, out.getHeight() / 2.0);
            g.rotate(Math.PI / 2 * quarterTurns);
            g.translate(-w / 2.0, -h / 2.0);
            g.drawImage(src, 0, 0, null);
        } finally {
            g.dispose();
        }
        return out;
    }
}
