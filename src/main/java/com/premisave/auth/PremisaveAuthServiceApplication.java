package com.premisave.auth;

import com.premisave.auth.settings.RuntimeSettingsBootListener;
import io.github.cdimascio.dotenv.Dotenv;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class PremisaveAuthServiceApplication {

    public static void main(String[] args) {
        // Load .env file from project root or classpath
        Dotenv dotenv = Dotenv.configure()
                              .ignoreIfMissing()  // don't fail if .env is missing
                              .load();

        // Set all .env variables as system properties so Spring can read them
        dotenv.entries().forEach(entry -> System.setProperty(entry.getKey(), entry.getValue()));

        // Start Spring Boot
        SpringApplication application = new SpringApplication(PremisaveAuthServiceApplication.class);
        // Puts the settings saved from the admin screens in front of .env before any bean is built.
        application.addListeners(new RuntimeSettingsBootListener());
        application.run(args);
    }
}
