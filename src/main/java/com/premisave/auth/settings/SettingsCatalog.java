package com.premisave.auth.settings;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/** Everything this service lets an administrator change, and which requests each feature switch stops. */
@Component
public class SettingsCatalog {

    /** A request the feature switch stops while it is off. [method] is * for any method. A path that starts with = must match exactly. */
    public record FeatureRoute(String method, String pathPrefix, String feature, String message) {
        boolean matches(String requestMethod, String path) {
            if (!"*".equals(method) && !method.equalsIgnoreCase(requestMethod)) {
                return false;
            }
            if (pathPrefix.startsWith("=")) {
                return path.equals(pathPrefix.substring(1));
            }
            return path.equals(pathPrefix) || path.startsWith(pathPrefix + "/");
        }
    }

    private final List<SettingDef> settings = List.of(
            SettingDef.url("frontend.url", "Web app address", "Addresses", "Where the web app is served. Used in emails and redirects.", "FRONTEND_URL", true),
            SettingDef.url("backend.url", "This service address", "Addresses", "The public address of the auth service.", "BACKEND_URL", false),
            SettingDef.text("oauth.allowed-redirect-uris", "Allowed sign in redirects", "Addresses", "Addresses social sign in may return to, separated by commas.", "OAUTH_ALLOWED_REDIRECT_URIS", true),
            SettingDef.text("email.support", "Support email", "Addresses", "Shown to people who need help.", "SUPPORT_EMAIL", true),
            SettingDef.number("rate-limit.requests-per-minute", "Requests per minute", "Limits", "How many calls one client may make in a minute before it is slowed down.", "RATE_LIMIT_REQUESTS_PER_MINUTE", false),
            SettingDef.number("app.security.max-devices-per-user", "Devices per person", "Limits", "The most devices remembered for one person.", "SECURITY_MAX_DEVICES_PER_USER", true),
            SettingDef.number("id-verification.max-accounts-per-document", "Accounts per identity document", "Limits", "How many accounts may be verified with the same national ID or driving licence.", "ID_VERIFICATION_MAX_ACCOUNTS_PER_DOCUMENT", true),
            SettingDef.number("app.security.session-ttl-days", "Session length (days)", "Limits", "How long a sign in lasts.", "SECURITY_SESSION_TTL_DAYS", true),
            SettingDef.number("app.security.login-max-failures", "Failed sign ins before a lockout", "Limits", "Wrong passwords allowed before the account is locked for a while.", "SECURITY_LOGIN_MAX_FAILURES", true),
            SettingDef.number("app.security.login-lockout-minutes", "Lockout length (minutes)", "Limits", "How long the first lockout lasts.", "SECURITY_LOGIN_LOCKOUT_MINUTES", true),
            SettingDef.number("app.security.audit-retention-days", "Keep the audit trail (days)", "Limits", "Older security records are deleted.", "SECURITY_AUDIT_RETENTION_DAYS", true),
            SettingDef.flag("app.security.login-email-notifications", "Email on every sign in", "Security options", "Send an email each time someone signs in.", "SECURITY_LOGIN_EMAIL_NOTIFICATIONS", true),
            SettingDef.flag("app.security.new-device-alerts", "New device alerts", "Security options", "Tell people when a new device signs in.", "SECURITY_NEW_DEVICE_ALERTS", true),
            SettingDef.flag("app.security.suspicious-login-alerts", "Suspicious sign in alerts", "Security options", "Tell people about sign ins that look unusual.", "SECURITY_SUSPICIOUS_LOGIN_ALERTS", true),
            SettingDef.flag("app.security.device-trust-enabled", "Trusted devices", "Security options", "Remember devices people trust.", "SECURITY_DEVICE_TRUST_ENABLED", true),
            SettingDef.flag("app.security.session-revocation-enabled", "Sign out other sessions", "Security options", "Let people end their other sessions.", "SECURITY_SESSION_REVOCATION_ENABLED", true),
            SettingDef.flag("app.security.hide-existing-accounts", "Hide existing accounts", "Security options", "Sign up answers the same whether or not the email is already registered.", "SECURITY_HIDE_EXISTING_ACCOUNTS", true),
            SettingDef.flag("app.security.ip-geolocation-enabled", "Look up where a sign in came from", "Security options", "Use the address below to find the country and city of a sign in.", "SECURITY_IP_GEOLOCATION_ENABLED", true),
            SettingDef.url("app.security.ip-geolocation-url", "Location lookup address", "Security options", "The service that finds a place from an IP address. {ip} stands for the address.", "SECURITY_IP_GEOLOCATION_URL", true),
            SettingDef.feature("feature.signup", "Sign up", "People can create new accounts."),
            SettingDef.feature("feature.social-login", "Google, Facebook and GitHub sign in", "People can sign in with a social account."),
            SettingDef.feature("feature.home-owner-applications", "Home owner applications", "People can start and submit home owner applications.")
    );

    private final List<FeatureRoute> routes = List.of(
            new FeatureRoute("POST", "/auth/signup", "feature.signup", "Sign up is switched off for now. Please try again later."),
            new FeatureRoute("POST", "/auth/google", "feature.social-login", "Social sign in is switched off for now. Use your email and password."),
            new FeatureRoute("POST", "/auth/facebook", "feature.social-login", "Social sign in is switched off for now. Use your email and password."),
            new FeatureRoute("POST", "/auth/github", "feature.social-login", "Social sign in is switched off for now. Use your email and password."),
            new FeatureRoute("POST", "/home-owner/applications", "feature.home-owner-applications", "Home owner applications are switched off for now. Please try again later.")
    );

    public List<SettingDef> all() {
        return settings;
    }

    public Optional<SettingDef> find(String key) {
        return settings.stream().filter(d -> d.key().equals(key)).findFirst();
    }

    public List<FeatureRoute> routes() {
        return routes;
    }
}
