package com.possystem.backend.user.repository;

import com.possystem.backend.common.enums.UserStatus;
import com.possystem.backend.user.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, String> {
    @Override
    @EntityGraph(attributePaths = {"customerProfile", "employeeProfile"})
    Page<User> findAll(Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"roles", "customerProfile", "employeeProfile"})
    Optional<User> findById(String id);

    @EntityGraph(attributePaths = {"roles", "customerProfile", "employeeProfile"})
    Optional<User> findByUsername(String username);
    boolean existsByUsername(String username);

    @Query("SELECT u.status, u.passwordChangedAt FROM User u WHERE u.username = :username")
    List<Object[]> findAuthStateByUsername(@Param("username") String username);
    Page<User> findByUsernameContainingIgnoreCaseOrFullNameContainingIgnoreCase(
            String username,
            String fullName,
            Pageable pageable
    );

    Page<User> findByUsernameContainingIgnoreCaseOrFullNameContainingIgnoreCaseAndRoles_Name(
            String username,
            String fullName,
            String roleName,
            Pageable pageable
    );

    Page<User> findByUsernameContainingIgnoreCaseOrFullNameContainingIgnoreCaseAndStatus(
            String username,
            String fullName,
            UserStatus status,
            Pageable pageable
    );

    Page<User> findByUsernameContainingIgnoreCaseOrFullNameContainingIgnoreCaseAndRoles_NameAndStatus(
            String username,
            String fullName,
            String roleName,
            UserStatus status,
            Pageable pageable
    );
    Page<User> findByRoles_Name(String roleName, Pageable pageable);
    Page<User> findByRoles_NameAndStatus(String roleName, UserStatus status, Pageable pageable);
    Page<User> findByStatus(UserStatus status, Pageable pageable);
    @EntityGraph(attributePaths = {"roles", "customerProfile", "employeeProfile"})
    Optional<User> findByEmail(String email);

    @EntityGraph(attributePaths = {"roles", "customerProfile", "employeeProfile"})
    Optional<User> findByPhone(String phone);

    @EntityGraph(attributePaths = {"roles", "customerProfile", "employeeProfile"})
    List<User> findAllByPhone(String phone);

    boolean existsByPhone(String phone);

    boolean existsByPhoneAndIdNot(String phone, String id);

    @EntityGraph(attributePaths = {"customerProfile", "employeeProfile"})
    @Query(value = "SELECT DISTINCT u FROM User u JOIN u.roles r WHERE r.name IN :roleNames", countQuery = "SELECT COUNT(DISTINCT u) FROM User u JOIN u.roles r WHERE r.name IN :roleNames")
    Page<User> findByRoles_NameIn(@Param("roleNames") List<String> roleNames, Pageable pageable);

    @Query("""
        SELECT COUNT(u)
        FROM User u
        JOIN u.roles r
        WHERE r.name = 'CUSTOMER'
          AND u.createdAt BETWEEN :start AND :end
    """)
    long countNewMembersToday(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @EntityGraph(attributePaths = {"customerProfile", "employeeProfile"})
    @Query(value = """
        SELECT DISTINCT u FROM User u
        JOIN u.roles r
        WHERE (:keyword IS NULL OR :keyword = ''
               OR LOWER(u.username) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(u.fullName) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(u.phone) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(u.email) LIKE LOWER(CONCAT('%', :keyword, '%')))
          AND (:roleName IS NULL OR :roleName = '' OR r.name = :roleName)
          AND (:roleNames IS NULL OR r.name IN :roleNames)
          AND (:status IS NULL OR u.status = :status)
    """, countQuery = """
        SELECT COUNT(DISTINCT u) FROM User u
        JOIN u.roles r
        WHERE (:keyword IS NULL OR :keyword = ''
               OR LOWER(u.username) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(u.fullName) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(u.phone) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(u.email) LIKE LOWER(CONCAT('%', :keyword, '%')))
          AND (:roleName IS NULL OR :roleName = '' OR r.name = :roleName)
          AND (:roleNames IS NULL OR r.name IN :roleNames)
          AND (:status IS NULL OR u.status = :status)
    """)
    Page<User> searchUsers(
            @Param("keyword") String keyword,
            @Param("roleName") String roleName,
            @Param("roleNames") List<String> roleNames,
            @Param("status") UserStatus status,
            Pageable pageable
    );
}
