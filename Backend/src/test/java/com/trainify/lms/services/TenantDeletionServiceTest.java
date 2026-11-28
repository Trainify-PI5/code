package com.trainify.lms.services;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(TenantDeletionServiceTest.Config.class)
@WithMockUser(roles = "SUPER_ADMIN")
public class TenantDeletionServiceTest {
    @Configuration
    @EnableTransactionManagement
    @EnableMethodSecurity
    static class Config {
        @Bean DataSource dataSource() {
            JdbcDataSource source = new JdbcDataSource();
            source.setURL("jdbc:h2:mem:tenantDeletion;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
            return source;
        }
        @Bean JdbcTemplate jdbc(DataSource source) { return new JdbcTemplate(source); }
        @Bean DataSourceTransactionManager transactions(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean S3Service storage() { return mock(S3Service.class); }
        @Bean TenantDeletionService service(JdbcTemplate jdbc, S3Service storage) {
            return new TenantDeletionService(jdbc, storage);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired TenantDeletionService service;
    @Autowired S3Service storage;
    private final UUID company = UUID.randomUUID();
    private final UUID retained = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();

    @BeforeEach
    void setup() {
        reset(storage);
        jdbc.execute("DROP ALL OBJECTS");
        jdbc.execute("CREATE TABLE tenants(id UUID PRIMARY KEY, name VARCHAR, logo_url VARCHAR)");
        jdbc.execute("CREATE TABLE users(id UUID PRIMARY KEY, tenant_id UUID REFERENCES tenants(id), role VARCHAR)");
        jdbc.execute("CREATE TABLE courses(id UUID PRIMARY KEY, tenant_id UUID REFERENCES tenants(id), instructor_id UUID REFERENCES users(id))");
        jdbc.execute("CREATE TABLE enrollments(id UUID PRIMARY KEY, tenant_id UUID REFERENCES tenants(id), course_id UUID REFERENCES courses(id), user_id UUID REFERENCES users(id))");
        jdbc.execute("CREATE TABLE media_assets(id UUID PRIMARY KEY, tenant_id UUID REFERENCES tenants(id), s3_key VARCHAR, course_id UUID REFERENCES courses(id))");
        jdbc.update("INSERT INTO tenants(id,name) VALUES(?,?)", company, "TestB");
        for (String table : List.of("user_assessment_answers", "assessment_attempts", "lesson_progress",
                "certifications", "forum_posts", "forum_threads", "notifications", "activity_logs",
                "company_invitations", "course_generation_drafts", "ai_embeddings", "ai_documents",
                "assessment_options", "assessment_questions", "assessments", "lessons", "modules")) {
            jdbc.execute("CREATE TABLE " + table + "(id UUID PRIMARY KEY, tenant_id UUID REFERENCES tenants(id))");
            jdbc.update("INSERT INTO " + table + " VALUES(?,?)", UUID.randomUUID(), company);
        }
        jdbc.update("INSERT INTO tenants VALUES(?,?,?)", retained, "NovaTech", null);
        jdbc.update("UPDATE tenants SET logo_url='s3:logo.png' WHERE id=?", company);
        jdbc.update("INSERT INTO users VALUES(?,?,?)", user, company, "ADMIN");
        jdbc.update("INSERT INTO users VALUES(?,?,?)", UUID.randomUUID(), retained, "SUPER_ADMIN");
        jdbc.update("INSERT INTO courses VALUES(?,?,?)", course, company, user);
        jdbc.update("INSERT INTO enrollments VALUES(?,?,?,?)", UUID.randomUUID(), company, course, user);
        jdbc.update("INSERT INTO media_assets VALUES(?,?,?,?)",
                UUID.randomUUID(), company, "material.pdf", course);
    }

    @Test void deletesOnlySelectedCompanyAndAllowsRetry() {
        service.delete(company, retained, "TestB");
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM tenants WHERE id=?", Integer.class, company));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM users WHERE tenant_id=?", Integer.class, retained));
        verify(storage).deleteFileAsync("material.pdf");
        verify(storage).deleteFileAsync("logo.png");
        assertDoesNotThrow(() -> service.delete(company, retained, "TestB"));
    }

    @Test void refusesCurrentCompanyAndWrongName() {
        assertThrows(IllegalArgumentException.class, () -> service.delete(retained, retained, "NovaTech"));
        assertThrows(IllegalArgumentException.class, () -> service.delete(company, retained, "Outro nome"));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM tenants", Integer.class));
        verifyNoInteractions(storage);
    }

    @Test void deletesAnotherCompanyWithSuperAdministratorWhileKeepingCurrentAccess() {
        jdbc.update("UPDATE users SET role='SUPER_ADMIN' WHERE id=?", user);
        service.delete(company, retained, "TestB");
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM users WHERE tenant_id=?", Integer.class, company));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM users WHERE tenant_id=? AND role='SUPER_ADMIN'", Integer.class, retained));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM tenants WHERE id=?", Integer.class, retained));
    }

    @Test void rollsBackAllChangesWhenAReferencePreventsDeletion() {
        jdbc.execute("CREATE TABLE protected_reference(tenant_id UUID REFERENCES tenants(id))");
        jdbc.update("INSERT INTO protected_reference VALUES(?)", company);
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> service.delete(company, retained, "TestB"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM courses WHERE id=?", Integer.class, course));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM company_invitations WHERE tenant_id=?", Integer.class, company));
        verifyNoInteractions(storage);
    }

    @Test void storageSchedulingFailureDoesNotReportDatabaseDeletionAsFailed() {
        doThrow(new IllegalStateException("Executor indisponível")).when(storage).deleteFileAsync("material.pdf");
        assertDoesNotThrow(() -> service.delete(company, retained, "TestB"));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM tenants WHERE id=?", Integer.class, company));
        verify(storage).deleteFileAsync("logo.png");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void rejectsCompanyAdministrator() {
        assertThrows(AccessDeniedException.class, () -> service.delete(company, retained, "TestB"));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM tenants", Integer.class));
    }
}
