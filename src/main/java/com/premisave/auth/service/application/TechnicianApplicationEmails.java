package com.premisave.auth.service.application;

import com.premisave.auth.entity.TechnicianApplication;
import com.premisave.auth.enums.TechnicianApplicationStatus;
import com.premisave.auth.service.EmailService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.FileCopyUtils;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Emails the applicant when the application is received and whenever a reviewer decides something. Runs in the
 * background and never throws: a mail problem must not undo a review decision.
 */
@Slf4j
@Service
public class TechnicianApplicationEmails {

    private static final String TEMPLATE = "templates/email/application-update-email.html";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm");

    private final EmailService emailService;
    private final ResourceLoader resourceLoader;

    @Value("${frontend.url:http://localhost:3000}")
    private String frontendUrl;

    @Value("${email.support:thepeacemakerske@gmail.com}")
    private String supportEmail;

    public TechnicianApplicationEmails(EmailService emailService, ResourceLoader resourceLoader) {
        this.emailService = emailService;
        this.resourceLoader = resourceLoader;
    }

    @Async
    public void submitted(TechnicianApplication app, boolean again) {
        send(app, again ? "We received your updates" : "We received your application",
                again ? "Thank you for the changes. Your application is back in the queue and a reviewer will look again."
                        : "Thank you for applying to become a technician. A reviewer will check your skills and documents, and we will email you at every step.",
                null, "Track your application");
    }

    @Async
    public void decided(TechnicianApplication app, String message) {
        TechnicianApplicationStatus status = app.getStatus();
        switch (status) {
            case IN_REVIEW -> send(app, "A reviewer has started on your application",
                    "Your application is being reviewed. You do not need to do anything right now.", message, "Open your application");
            case INFO_REQUESTED -> send(app, "We need something from you",
                    "The reviewer needs a change or an extra document before the review can go on. Update your application and submit it again.",
                    message, "Update my application");
            case REJECTED -> send(app, "Your application was not approved",
                    "We could not approve your application this time. You can read the reviewer's note below and apply again when you are ready.",
                    message, "Open your application");
            case APPROVED -> send(app, "Welcome, you are now a technician",
                    "Your application was approved. Sign out and sign in again so your technician access takes effect everywhere, then set yourself as available to start receiving jobs.",
                    message, "Go to Premisave");
            default -> send(app, "Your application was updated",
                    "The status of your application is now " + status.getLabel() + ".", message, "Open your application");
        }
    }

    private void send(TechnicianApplication app, String headline, String intro, String message, String cta) {
        if (app.getApplicantEmail() == null || app.getApplicantEmail().isBlank()) {
            return;
        }
        try {
            TechnicianApplicationStatus shown = app.getStatus();
            Map<String, String> vars = new LinkedHashMap<>();
            vars.put("title", HtmlUtils.htmlEscape(headline));
            vars.put("applicantName", HtmlUtils.htmlEscape(firstName(app.getApplicantName())));
            vars.put("headline", HtmlUtils.htmlEscape(headline));
            vars.put("statusLabel", HtmlUtils.htmlEscape(shown.getLabel()));
            vars.put("statusColor", shown.getColor());
            vars.put("intro", HtmlUtils.htmlEscape(intro));
            vars.put("messageBlock", messageBlock(message));
            vars.put("stepsHtml", "");
            vars.put("detailsRows", detailsRows(app, shown));
            vars.put("ctaLink", frontendUrl + "/account/technician");
            vars.put("ctaLabel", HtmlUtils.htmlEscape(cta));
            vars.put("supportEmail", HtmlUtils.htmlEscape(supportEmail));
            vars.put("currentYear", String.valueOf(Year.now().getValue()));
            emailService.sendEmail(app.getApplicantEmail(), headline + ": " + app.getApplicationNumber(), render(vars));
        } catch (Exception e) {
            log.error("Could not send technician application email for {}: {}", app.getApplicationNumber(), e.getMessage());
        }
    }

    private String messageBlock(String message) {
        if (message == null || message.isBlank()) {
            return "";
        }
        String safe = HtmlUtils.htmlEscape(message.trim()).replace("\r\n", "<br>").replace("\n", "<br>");
        return "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" "
                + "style=\"margin:6px 0 22px;background-color:#F6F4FD;border:1px solid #E6E2F7;border-radius:14px;\"><tr>"
                + "<td style=\"padding:16px 18px;font-size:15px;line-height:1.65;color:#3D3A63;\">"
                + "<div style=\"margin:0 0 6px;font-size:11.5px;letter-spacing:0.6px;text-transform:uppercase;font-weight:700;color:#7A77A3;\">"
                + "Message from the reviewer</div>" + safe + "</td></tr></table>";
    }

    private String detailsRows(TechnicianApplication app, TechnicianApplicationStatus shown) {
        String[][] rows = {
                {"Application number", app.getApplicationNumber()},
                {"Status", shown.getLabel()},
                {"Last update", LocalDateTime.now().format(WHEN)}};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rows.length; i++) {
            String border = i == rows.length - 1 ? "none" : "1px solid #E6E2F7";
            sb.append("<tr><td style=\"padding:13px 18px;width:42%;vertical-align:top;font-size:11.5px;letter-spacing:0.6px;")
                    .append("text-transform:uppercase;color:#7A77A3;border-bottom:").append(border).append(";\">")
                    .append(HtmlUtils.htmlEscape(rows[i][0]))
                    .append("</td><td style=\"padding:13px 18px;vertical-align:top;font-size:14px;font-weight:700;color:#15123A;border-bottom:")
                    .append(border).append(";\">").append(HtmlUtils.htmlEscape(rows[i][1] == null ? "" : rows[i][1])).append("</td></tr>");
        }
        return sb.toString();
    }

    private static String firstName(String full) {
        return full == null || full.isBlank() ? "there" : full.trim().split("\\s+")[0];
    }

    private String render(Map<String, String> vars) throws IOException {
        Resource resource = resourceLoader.getResource("classpath:" + TEMPLATE);
        String template = FileCopyUtils.copyToString(new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8));
        for (Map.Entry<String, String> entry : vars.entrySet()) {
            template = template.replace("{{" + entry.getKey() + "}}", entry.getValue());
        }
        return template;
    }
}
