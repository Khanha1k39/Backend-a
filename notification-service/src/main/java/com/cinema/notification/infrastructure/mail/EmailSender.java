package com.cinema.notification.infrastructure.mail;

import com.cinema.notification.config.NotificationProperties;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
public class EmailSender {

    public static final String QR_CONTENT_ID = "qrCode";

    private final JavaMailSender mailSender;
    private final NotificationProperties properties;

    public EmailSender(JavaMailSender mailSender, NotificationProperties properties) {
        this.mailSender = mailSender;
        this.properties = properties;
    }

    public void sendHtml(String to, String subject, String htmlBody, byte[] inlineQrPng) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            boolean multipart = inlineQrPng != null && inlineQrPng.length > 0;
            MimeMessageHelper helper = new MimeMessageHelper(message, multipart, StandardCharsets.UTF_8.name());
            helper.setFrom(properties.mailFrom());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(htmlBody, true);
            if (multipart) {
                helper.addInline(QR_CONTENT_ID, new ByteArrayResource(inlineQrPng), "image/png");
            }
            mailSender.send(message);
        } catch (MessagingException e) {
            throw new MailSendException("Failed to build email message to " + to, e);
        }
    }
}
