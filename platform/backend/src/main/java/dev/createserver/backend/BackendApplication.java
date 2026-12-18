package dev.createserver.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BackendApplication {
    public static void main(String[] args) {
        if (java.util.Arrays.stream(args).anyMatch(arg -> arg.startsWith("--generate-alpha-keys="))) {
            throw new IllegalArgumentException("Alpha keys have been retired. Registration is open.");
        }
        SpringApplication.run(BackendApplication.class, args);
    }
}
