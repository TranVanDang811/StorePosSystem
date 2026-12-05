package com.possystem.backend.shift.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PosTerminalStatusResponse {
    String terminalId;
    boolean occupied;
    boolean occupiedByCurrentUser;
    String occupiedByUsername;
    String occupiedByFullName;
    boolean hasOpenShift;
    String openShiftCode;
    String shiftOpenedByUsername;
    String shiftOpenedByFullName;
    LocalDateTime lockedAt;
}
