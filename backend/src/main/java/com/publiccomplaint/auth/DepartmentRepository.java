package com.publiccomplaint.auth;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Database access for {@code staff_portal.departments} (the department directory). */
public interface DepartmentRepository extends JpaRepository<DepartmentEntity, String> {

    Optional<DepartmentEntity> findByCodeIgnoreCase(String code);

    boolean existsByDisplayNameIgnoreCase(String displayName);

    List<DepartmentEntity> findAllByOrderByDisplayNameAsc();
}
