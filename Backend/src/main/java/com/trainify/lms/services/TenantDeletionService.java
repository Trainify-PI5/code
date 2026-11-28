package com.trainify.lms.services;

import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class TenantDeletionService {
    private final JdbcTemplate jdbc;
    private final S3Service s3Service;

    private static final List<String> TABLES = List.of(
            "user_assessment_answers", "assessment_attempts", "lesson_progress",
            "certifications", "forum_posts", "forum_threads", "notifications",
            "activity_logs", "company_invitations", "course_generation_drafts",
            "ai_embeddings", "ai_documents", "assessment_options", "assessment_questions",
            "assessments", "lessons", "modules", "media_assets", "enrollments", "courses", "users");

    @Transactional
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @CacheEvict(value = "courses", allEntries = true)
    public void delete(UUID id, UUID currentTenantId, String confirmationName) {
        if (id.equals(currentTenantId)) {
            throw new IllegalArgumentException("Não é possível excluir a empresa da sua sessão.");
        }
        List<String> names = jdbc.queryForList("SELECT name FROM tenants WHERE id = ? FOR UPDATE", String.class, id);
        if (names.isEmpty()) return;
        if (!names.getFirst().equals(confirmationName.trim())) {
            throw new IllegalArgumentException("Digite o nome completo da empresa para confirmar.");
        }
        jdbc.queryForObject("SELECT set_config('app.current_tenant_id', ?, true)", String.class, id.toString());
        jdbc.queryForList("SELECT id FROM users WHERE tenant_id = ? FOR UPDATE", UUID.class, id);
        Long administrators = jdbc.queryForObject(
                "SELECT count(*) FROM users WHERE tenant_id = ? AND role = 'SUPER_ADMIN'", Long.class, id);
        if (administrators != null && administrators > 0) {
            throw new IllegalArgumentException("Esta empresa possui um superadministrador e não pode ser excluída.");
        }
        List<String> files = new java.util.ArrayList<>(jdbc.queryForList(
                "SELECT s3_key FROM media_assets WHERE tenant_id = ? AND s3_key IS NOT NULL", String.class, id));
        jdbc.queryForList("SELECT logo_url FROM tenants WHERE id = ? AND logo_url LIKE 's3:%'", String.class, id)
                .forEach(logo -> files.add(logo.substring(3)));
        for (String table : TABLES) {
            jdbc.update("DELETE FROM " + table + " WHERE tenant_id = ?", id);
        }
        jdbc.update("DELETE FROM tenants WHERE id = ?", id);
        jdbc.queryForObject("SELECT set_config('app.current_tenant_id', ?, true)", String.class, currentTenantId.toString());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                for (String file : files) {
                    try {
                        s3Service.deleteFileAsync(file);
                    } catch (RuntimeException error) {
                        log.error("Não foi possível agendar a remoção do arquivo da empresa {}", id, error);
                    }
                }
            }
        });
    }
}
