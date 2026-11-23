package com.dockyard.server.module.deploy.notify;

import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Properties;

/**
 * Email notification channel (SMTP): builds a JavaMailSender dynamically from the channel
 * config; no global mail configuration needed
 */
@Slf4j
@Component
public class EmailChannel implements NotifyChannel {

    @Override
    public String type() {
        return "email";
    }

    @Override
    public void send(Map<String, String> config, String text) {
        String host = get(config, "host");
        String username = get(config, "username");
        String to = get(config, "to");
        if (isBlank(host) || isBlank(username) || isBlank(to)) {
            throw new IllegalArgumentException("Email channel requires host, username and to to be configured");
        }
        String from = isBlank(get(config, "from")) ? username : get(config, "from").trim();
        String subject = isBlank(get(config, "subject")) ? "[DockYard Deploy Notification]" : get(config, "subject").trim();
        boolean ssl = "true".equalsIgnoreCase(get(config, "ssl"));
        int port = parsePort(get(config, "port"), ssl);

        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host.trim());
        sender.setPort(port);
        sender.setUsername(username.trim());
        sender.setPassword(get(config, "password") == null ? "" : get(config, "password"));
        sender.setDefaultEncoding("UTF-8");
        Properties props = sender.getJavaMailProperties();
        props.put("mail.transport.protocol", "smtp");
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.connectiontimeout", "5000");
        props.put("mail.smtp.timeout", "5000");
        props.put("mail.smtp.writetimeout", "5000");
        if (ssl) {
            props.put("mail.smtp.ssl.enable", "true");
            props.put("mail.smtp.socketFactory.port", String.valueOf(port));
            props.put("mail.smtp.socketFactory.class", "javax.net.ssl.SSLSocketFactory");
        } else {
            props.put("mail.smtp.starttls.enable", "true");
        }

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(splitTo(to));
        message.setSubject(subject);
        message.setText(text);
        sender.send(message);
        log.info("[email] notification sent to={}", to);
    }

    private String[] splitTo(String to) {
        String[] parts = to.split(",");
        return java.util.Arrays.stream(parts)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
    }

    private int parsePort(String port, boolean ssl) {
        if (!isBlank(port)) {
            try {
                return Integer.parseInt(port.trim());
            } catch (NumberFormatException ignored) {
                // fallthrough to the default port
            }
        }
        return ssl ? 465 : 25;
    }

    private String get(Map<String, String> config, String key) {
        return config == null ? null : config.get(key);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
