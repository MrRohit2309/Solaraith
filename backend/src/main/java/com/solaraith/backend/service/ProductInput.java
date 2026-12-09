package com.solaraith.backend.service;

import java.util.regex.Pattern;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class ProductInput {
    private static final Pattern OPERATOR = Pattern.compile(
        "(?i)workflow[ _-]?(?:id|scope|approval|mode|configuration)|backend activation|gemini[ _-]?(?:api|key|[0-9])|"
        + "SOLARAITH_REMOTE|remote inference|activation commands?|project[ _-]?id.{0,45}workflow|mvn spring-boot:run");
    private static final Pattern SECRET = Pattern.compile(
        "(?i)\\b(?:api[ _-]?key|access[ _-]?token|secret|password)\\s*[:=]\\s*\\S+|Bearer\\s+\\S{8,}|AIza[\\w-]{25,}|sk-[\\w-]{16,}|-----BEGIN .*PRIVATE KEY");
    private final Environment env;
    public ProductInput(Environment env) { this.env=env; }

    public static void product(String text) {
        if (text==null || text.isBlank() || text.length()>6000)
            throw new IllegalArgumentException("Describe the product in 1–6000 characters.");
        rejectMetadata(text);
    }

    static void rejectMetadata(String text) {
        if (OPERATOR.matcher(text).find() || SECRET.matcher(text).find())
            throw new IllegalArgumentException("Describe the application and its users. Remove credentials and platform activation instructions.");
    }

    public void safe(String text) {
        product(text);
        for (String key : new String[]{"GEMINI_API_KEY","SOLARAITH_OPENAI_COMPATIBLE_API_KEY","JWT_SECRET","DB_PASSWORD","SPRING_DATASOURCE_PASSWORD"}) {
            String value=env.getProperty(key,"");
            if (value.length()>=6 && text.contains(value)) throw new IllegalArgumentException("Remove sensitive values before continuing.");
        }
    }
}
