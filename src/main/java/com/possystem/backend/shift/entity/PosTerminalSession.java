package com.possystem.backend.shift.entity;

import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Entity
@Table(
        name = "pos_terminal_session",
        uniqueConstraints = @UniqueConstraint(name = "uk_pos_terminal_id", columnNames = "terminal_id")
)
public class PosTerminalSession {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    String id;

    @Column(name = "terminal_id", nullable = false, length = 50)
    String terminalId;

    @Column(name = "user_id", length = 64)
    String userId;

    @Column(name = "username", nullable = false, length = 100)
    String username;

    @Column(name = "full_name", length = 150)
    String fullName;

    @Column(name = "session_jti", length = 100)
    String sessionJti;

    @Column(name = "active", nullable = false)
    @Builder.Default
    boolean active = true;

    LocalDateTime lockedAt;

    LocalDateTime lastHeartbeatAt;

    LocalDateTime expiresAt;
}
