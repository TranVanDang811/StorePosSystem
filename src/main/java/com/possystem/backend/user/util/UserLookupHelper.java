package com.possystem.backend.user.util;

import com.possystem.backend.common.enums.UserStatus;
import com.possystem.backend.user.entity.User;
import com.possystem.backend.user.repository.UserRepository;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Resolves a single User safely by phone number without failing on legacy duplicates.
 */
public final class UserLookupHelper {

    private UserLookupHelper() {
    }

    public static Optional<User> findBestByPhone(UserRepository userRepository, String rawPhone) {
        if (userRepository == null || rawPhone == null || rawPhone.isBlank()) {
            return Optional.empty();
        }
        String cleanPhone = rawPhone.trim();
        List<User> matches = userRepository.findAllByPhone(cleanPhone);
        if (matches != null && !matches.isEmpty()) {
            return matches.stream()
                    .filter(Objects::nonNull)
                    .min(Comparator
                            .comparing((User u) -> u.getStatus() != UserStatus.ACTIVE)
                            .thenComparing(u -> u.getCustomerProfile() == null)
                            .thenComparing(u -> u.getEmployeeProfile() == null)
                            .thenComparing(User::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())));
        }
        return userRepository.findByPhone(cleanPhone);
    }
}
