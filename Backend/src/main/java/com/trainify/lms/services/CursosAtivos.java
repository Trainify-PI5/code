package com.trainify.lms.services;

import com.trainify.lms.domain.entities.Course;
import com.trainify.lms.repositories.CourseRepository;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Cursos excluidos continuam no banco (exclusao logica, deleted_at), e o
 * Hibernate passa a ignora-los. Uma matricula ou certificado que aponta para um
 * deles quebra ao ler o titulo do curso. Aqui se descobre, com uma consulta so,
 * quais dos cursos referenciados ainda existem, sem carregar os excluidos.
 */
final class CursosAtivos {

    private CursosAtivos() {
    }

    static Set<UUID> entre(CourseRepository courseRepository, Stream<Course> referencias) {
        Set<UUID> ids = referencias
                .filter(Objects::nonNull)
                .map(Course::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Set.of();
        }
        return courseRepository.findAllById(ids).stream()
                .map(Course::getId)
                .collect(Collectors.toSet());
    }
}
