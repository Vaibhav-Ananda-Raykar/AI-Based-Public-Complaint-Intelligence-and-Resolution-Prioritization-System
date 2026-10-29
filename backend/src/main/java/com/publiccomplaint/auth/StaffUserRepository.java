package com.publiccomplaint.auth;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Database access for staff_portal.staff_users. */
public interface StaffUserRepository extends JpaRepository<StaffUserEntity, Long> {

    Optional<StaffUserEntity> findByEmailIgnoreCase(String email);

    Optional<StaffUserEntity> findByMobile(String mobile);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByMobile(String mobile);

    /** Assignable officers of one department (drives the admin officer picker). */
    List<StaffUserEntity> findByRoleAndDepartmentAndStatusOrderByFullNameAsc(
            String role, String department, String status);

    /** Every assignable officer, for the department-less admin view. */
    List<StaffUserEntity> findByRoleAndStatusOrderByFullNameAsc(String role, String status);

    /**
     * Admin staff directory search: every filter is optional (null or blank =
     * no filter) and the result is bounded by ordered SQL rather than an
     * in-memory scan of the table.
     */
    @Query("""
            SELECT s FROM StaffUserEntity s
            WHERE (:role IS NULL OR :role = '' OR UPPER(s.role) = UPPER(:role))
              AND (:department IS NULL OR :department = ''
                   OR UPPER(s.department) = UPPER(:department))
              AND (:status IS NULL OR :status = '' OR UPPER(s.status) = UPPER(:status))
              AND (:search IS NULL OR :search = ''
                   OR LOWER(s.fullName) LIKE LOWER(CONCAT('%', :search, '%'))
                   OR LOWER(s.email) LIKE LOWER(CONCAT('%', :search, '%')))
            ORDER BY s.fullName ASC
            """)
    List<StaffUserEntity> search(@Param("role") String role,
                                 @Param("department") String department,
                                 @Param("status") String status,
                                 @Param("search") String search);

    long countByRoleAndStatus(String role, String status);

    long countByDepartmentAndRoleAndStatus(String department, String role, String status);
}
