package com.possystem.backend.user.service.impl;

import com.possystem.backend.auth.service.JwtValidationCacheService;
import com.possystem.backend.common.enums.UserStatus;
import org.springframework.beans.factory.annotation.Autowired;
import com.possystem.backend.shift.service.PosTerminalSessionService;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.common.util.mapper.CustomerProfileMapper;
import com.possystem.backend.common.util.mapper.EmployeeProfileMapper;
import com.possystem.backend.common.util.mapper.UserMapper;
import com.possystem.backend.role.entity.Role;
import com.possystem.backend.role.repository.RoleRepository;
import com.possystem.backend.user.dto.UserCreationRequest;
import com.possystem.backend.user.dto.UserResponse;
import com.possystem.backend.user.dto.UserUpdateRequest;
import com.possystem.backend.user.entity.CustomerProfile;
import com.possystem.backend.user.entity.User;
import com.possystem.backend.user.repository.UserRepository;
import com.possystem.backend.user.service.UserService;
import com.possystem.backend.user.util.UserLookupHelper;
import java.time.LocalDateTime;
import org.springframework.transaction.annotation.Transactional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PostAuthorize;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class UserServiceImpl implements UserService {
    UserMapper userMapper;
    UserRepository userRepository;
    RoleRepository roleRepository;
    PasswordEncoder passwordEncoder;
    CustomerProfileMapper customerProfileMapper;
    EmployeeProfileMapper employeeProfileMapper;
    @lombok.experimental.NonFinal
    @Autowired(required = false)
    JwtValidationCacheService jwtValidationCacheService;

    @lombok.experimental.NonFinal
    @Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    PosTerminalSessionService posTerminalSessionService;
    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public UserResponse createUser(UserCreationRequest request) {

        // Kiểm tra phân quyền để chống Privilege Escalation
        var auth = SecurityContextHolder.getContext().getAuthentication();
        boolean isCallerAdmin = auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ADMIN") || a.getAuthority().equals("ROLE_ADMIN"));
        boolean isCallerManager = auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("MANAGE") || a.getAuthority().equals("ROLE_MANAGE"));

        String requestedRole = request.getRoles() != null
                ? request.getRoles().trim().replaceFirst("(?i)^ROLE_", "").toUpperCase(java.util.Locale.ROOT)
                : "";
        java.util.Set<String> allowedRoles = isCallerAdmin
                ? java.util.Set.of("ADMIN", "MANAGE", "EMPLOYEE", "CUSTOMER")
                : isCallerManager
                ? java.util.Set.of("EMPLOYEE", "CUSTOMER")
                : java.util.Set.of("CUSTOMER");
        if (!allowedRoles.contains(requestedRole)) {
            if ("ADMIN".equals(requestedRole)) {
                throw new AppException(ErrorCode.UNAUTHORIZED, "Chỉ Quản trị viên (ADMIN) mới có quyền tạo tài khoản ADMIN");
            }
            if ("MANAGE".equals(requestedRole)) {
                throw new AppException(ErrorCode.UNAUTHORIZED, "Chỉ Quản trị viên (ADMIN) mới có quyền tạo tài khoản Quản lý");
            }
            throw new AppException(ErrorCode.UNAUTHORIZED, "Nhân viên (EMPLOYEE) chỉ có quyền tạo tài khoản Khách hàng (CUSTOMER)");
        }

        User user = userMapper.toUser(request);

        String cleanPhone = normalizeAndValidateUniquePhone(user.getPhone(), null);
        user.setPhone(cleanPhone);

        Role role = roleRepository.findByName(requestedRole)
                .orElseThrow(() -> new AppException(ErrorCode.ROLE_NOT_FOUND));
        user.setRoles(Set.of(role));

        if ("CUSTOMER".equalsIgnoreCase(role.getName())) {
            // Khách hàng thì không bắt buộc username, password
            if (request.getUsername() != null && !request.getUsername().isBlank()) {
                String cleanUsername = request.getUsername().trim();
                if (userRepository.existsByUsername(cleanUsername)) {
                    throw new AppException(ErrorCode.USERNAME_ALREADY_EXISTS);
                }
                user.setUsername(cleanUsername);
            } else {
                user.setUsername(null);
            }

            if (request.getPassword() != null && !request.getPassword().isBlank()) {
                user.setPassword(passwordEncoder.encode(request.getPassword()));
            } else {
                user.setPassword(null);
            }

            if (user.getEmail() != null && user.getEmail().isBlank()) {
                user.setEmail(null);
            }

            if (user.getCustomerProfile() != null) {
                user.getCustomerProfile().setUser(user);
                if (!isCallerAdmin) {
                    // Prevent loyalty point minting / arbitrary tier assignment by non-ADMIN callers
                    user.getCustomerProfile().setLoyaltyPoints(0);
                    user.getCustomerProfile().setMembershipLevel("NONE");
                }
            } else {
                CustomerProfile cp = CustomerProfile.builder()
                        .user(user)
                        .loyaltyPoints(0)
                        .membershipLevel("NONE")
                        .build();
                user.setCustomerProfile(cp);
            }
        } else {
            // Nhân viên / quản lý / admin thì vẫn yêu cầu username, password
            if (request.getUsername() == null || request.getUsername().isBlank()) {
                throw new AppException(ErrorCode.USERNAME_INVALID);
            }
            String cleanUsername = request.getUsername().trim();
            if (cleanUsername.length() < 3) {
                throw new AppException(ErrorCode.USERNAME_INVALID);
            }
            if (userRepository.existsByUsername(cleanUsername)) {
                throw new AppException(ErrorCode.USERNAME_ALREADY_EXISTS);
            }
            user.setUsername(cleanUsername);

            if (request.getPassword() == null || request.getPassword().isBlank()) {
                throw new AppException(ErrorCode.PASSWORD_REQUIRED);
            }
            if (request.getPassword().length() < 6) {
                throw new AppException(ErrorCode.PASSWORD_INVALID);
            }
            user.setPassword(passwordEncoder.encode(request.getPassword()));

            if (user.getEmail() != null && user.getEmail().isBlank()) {
                user.setEmail(null);
            }

            if (user.getEmployeeProfile() != null) {
                user.getEmployeeProfile().setUser(user);
            }
        }
        try {
            user = userRepository.save(user);
        } catch (DataIntegrityViolationException exception) {
            throw new AppException(ErrorCode.USERNAME_ALREADY_EXISTS,exception);
        }

        return userMapper.toUserResponse(user);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    public Page<UserResponse> getUsers(List<String> roleNames, int page, int size) {
        int pageIndex = Math.max(0, page);
        int pageSize = size > 0 ? size : 10;
        Pageable pageable = PageRequest.of(pageIndex, pageSize, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<User> users;

        if (roleNames != null && !roleNames.isEmpty()) {
            users = userRepository.findByRoles_NameIn(roleNames, pageable);
        } else {
            users = userRepository.findAll(pageable);
        }

        return users.map(userMapper::toUserResponse);
    }

    @PostAuthorize("hasRole('ADMIN') or returnObject.username == authentication.name")
    public UserResponse getMyInfo() {
        var context = SecurityContextHolder.getContext();
        String name = context.getAuthentication().getName();

        User user = userRepository.findByUsername(name).orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

        return userMapper.toUserResponse(user);
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    public Page<UserResponse> searchUsers(String keyword, String roleName, UserStatus status, int page, int size) {
        return searchUsers(keyword, roleName, null, status, page, size);
    }

    @Override
    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
    public Page<UserResponse> searchUsers(String keyword, String roleName, List<String> roleNames, UserStatus status, int page, int size) {
        int pageIndex = Math.max(0, page);
        int pageSize = size > 0 ? size : 10;
        Pageable pageable = PageRequest.of(pageIndex, pageSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        String kw = (keyword != null && !keyword.trim().isEmpty()) ? keyword.trim() : null;
        String rName = (roleName != null && !roleName.trim().isEmpty()) ? roleName.trim() : null;
        List<String> rNames = (roleNames != null && !roleNames.isEmpty()) ? roleNames : null;

        Page<User> users = userRepository.searchUsers(kw, rName, rNames, status, pageable);
        return users.map(userMapper::toUserResponse);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public void deleteUser(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));
        userRepository.delete(user);
        if (jwtValidationCacheService != null) {
            jwtValidationCacheService.evictUserAuthState(user.getUsername());
        }
        if (posTerminalSessionService != null) {
            posTerminalSessionService.releaseAllForUser(user.getUsername());
        }
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public UserResponse changerStatus(String userId, UserStatus status) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

        user.setStatus(status);

        User saved = userRepository.save(user);
        if (jwtValidationCacheService != null) {
            jwtValidationCacheService.evictUserAuthState(saved.getUsername());
        }
        if (posTerminalSessionService != null && status != UserStatus.ACTIVE) {
            posTerminalSessionService.releaseAllForUser(saved.getUsername());
        }
        return userMapper.toUserResponse(saved);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public UserResponse updateRole(String userId, String roleName) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

        String cleanRole = roleName != null
                ? roleName.trim().replaceFirst("(?i)^ROLE_", "").toUpperCase(java.util.Locale.ROOT)
                : "";
        Role role = roleRepository.findByName(cleanRole)
                .orElseThrow(() -> new AppException(ErrorCode.ROLE_NOT_FOUND));

        Set<Role> newRoles = new HashSet<>();
        newRoles.add(role);
        user.setRoles(newRoles);
        user.setPasswordChangedAt(LocalDateTime.now()); // Invalidate active tokens holding stale elevated authorities

        User saved = userRepository.save(user);
        if (jwtValidationCacheService != null) {
            jwtValidationCacheService.evictUserAuthState(saved.getUsername());
        }
        return userMapper.toUserResponse(saved);
    }

    @Transactional
    public void changePassword(String userId, String oldPassword, String newPassword) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

        String currentUsername = SecurityContextHolder.getContext().getAuthentication().getName();
        boolean isSelf = user.getUsername() != null && user.getUsername().equals(currentUsername);
        boolean isAdmin = SecurityContextHolder.getContext().getAuthentication().getAuthorities()
                .stream()
                .anyMatch(auth -> auth.getAuthority().equals("ROLE_ADMIN") || auth.getAuthority().equals("ADMIN"));

        if (isSelf) {
            if (oldPassword == null || !passwordEncoder.matches(oldPassword, user.getPassword())) {
                throw new AppException(ErrorCode.INVALID_PASSWORD);
            }
        } else if (!isAdmin) {
            throw new AppException(ErrorCode.UNAUTHORIZED, "Bạn không có quyền đổi mật khẩu cho người dùng khác");
        } else {
            // Admin chỉ có quyền đổi mật khẩu cho tài khoản MANAGE và EMPLOYEE
            boolean isTargetManageOrEmployee = user.getRoles() != null && user.getRoles().stream().anyMatch(r -> {
                String roleName = r.getName() != null ? r.getName().toUpperCase() : "";
                return roleName.equals("MANAGE") || roleName.equals("EMPLOYEE")
                        || roleName.equals("ROLE_MANAGE") || roleName.equals("ROLE_EMPLOYEE");
            });
            if (!isTargetManageOrEmployee) {
                throw new AppException(ErrorCode.UNAUTHORIZED, "Quản trị viên (Admin) chỉ có quyền đổi mật khẩu cho tài khoản Quản lý (MANAGE) hoặc Nhân viên (EMPLOYEE)");
            }
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        user.setPasswordChangedAt(LocalDateTime.now());
        userRepository.save(user);
        if (jwtValidationCacheService != null) {
            jwtValidationCacheService.evictUserAuthState(user.getUsername());
        }
    }

    @org.springframework.transaction.annotation.Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse updateUser(String id, UserUpdateRequest request) {
        // Tìm user theo id
        User user = userRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

        userMapper.updateUser(user, request);

        if (user.getEmail() != null && user.getEmail().isBlank()) {
            user.setEmail(null);
        }
        user.setPhone(normalizeAndValidateUniquePhone(user.getPhone(), user.getId()));

        // Cập nhật thông tin profile
        if (user.getCustomerProfile() != null && request.getCustomerProfile() != null) {
            customerProfileMapper.updateCustomerProfileFromDto(request.getCustomerProfile(), user.getCustomerProfile());
        }

        if (user.getEmployeeProfile() != null && request.getEmployeeProfile() != null) {
            employeeProfileMapper.updateEmployeeProfileFromDto(request.getEmployeeProfile(), user.getEmployeeProfile());
        }

        try {
            user = userRepository.save(user);
        } catch (DataIntegrityViolationException exception) {
            throw new AppException(ErrorCode.DUPLICATE_RESOURCE, exception);
        }

        return userMapper.toUserResponse(user);
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE') or hasRole('EMPLOYEE') or hasRole('CUSTOMER')")
    public UserResponse getUserById(String userId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean isPrivileged = hasAnyAuthority(auth, "ADMIN", "ROLE_ADMIN", "MANAGE", "ROLE_MANAGE");
        boolean isEmployee = hasAnyAuthority(auth, "EMPLOYEE", "ROLE_EMPLOYEE");
        String callerName = auth != null ? auth.getName() : null;

        if (!isPrivileged && !isEmployee) {
            User current = (callerName != null) ? userRepository.findByUsername(callerName).orElse(null) : null;
            if (current == null || !current.getId().equals(userId)) {
                throw new AppException(ErrorCode.UNAUTHORIZED);
            }
            return userMapper.toUserResponse(current);
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

        boolean isSelf = callerName != null && callerName.equals(user.getUsername());
        if (!isPrivileged && !isSelf && hasPrivilegedRole(user)) {
            throw new AppException(ErrorCode.UNAUTHORIZED, "Nhân viên không có quyền xem thông tin tài khoản Quản lý/Admin");
        }

        UserResponse res = userMapper.toUserResponse(user);
        if (!isPrivileged && !isSelf && res != null) {
            res.setEmployeeProfile(null);
        }
        return res;
    }

    @PreAuthorize("hasRole('ADMIN') or hasRole('EMPLOYEE') or hasRole('MANAGE')")
    public UserResponse getCustomerByPhone(String phone) {
        User user = UserLookupHelper.findBestByPhone(userRepository, phone)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean isPrivileged = auth == null || hasAnyAuthority(auth, "ADMIN", "ROLE_ADMIN", "MANAGE", "ROLE_MANAGE");
        if (!isPrivileged && hasPrivilegedRole(user)) {
            throw new AppException(ErrorCode.UNAUTHORIZED, "Nhân viên không có quyền tra cứu thông tin tài khoản Quản lý/Admin");
        }

        UserResponse res = userMapper.toUserResponse(user);
        if (!isPrivileged && res != null) {
            res.setEmployeeProfile(null);
        }
        return res;
    }

    private boolean hasAnyAuthority(Authentication auth, String... names) {
        if (auth == null || auth.getAuthorities() == null) return false;
        java.util.Set<String> expected = java.util.Set.of(names);
        return auth.getAuthorities().stream().anyMatch(a -> expected.contains(a.getAuthority()));
    }

    private boolean hasPrivilegedRole(User target) {
        if (target == null || target.getRoles() == null) return false;
        return target.getRoles().stream().anyMatch(r -> {
            String n = r.getName() != null ? r.getName().trim().toUpperCase(java.util.Locale.ROOT) : "";
            return "ADMIN".equals(n) || "ROLE_ADMIN".equals(n) || "MANAGE".equals(n) || "ROLE_MANAGE".equals(n);
        });
    }

    private String normalizeAndValidateUniquePhone(String rawPhone, String excludeUserId) {
        if (rawPhone == null || rawPhone.isBlank()) {
            return null;
        }
        String cleanPhone = rawPhone.trim();
        boolean exists = (excludeUserId == null || excludeUserId.isBlank())
                ? (userRepository.existsByPhone(cleanPhone) || !userRepository.findAllByPhone(cleanPhone).isEmpty())
                : userRepository.existsByPhoneAndIdNot(cleanPhone, excludeUserId);
        if (exists) {
            throw new AppException(ErrorCode.PHONE_ALREADY_EXISTS);
        }
        return cleanPhone;
    }

    @Override
    public User getCurrentUser() {

        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !authentication.isAuthenticated()) {
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        }

        String username = authentication.getName();

        return userRepository.findByUsername(username)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));
    }
}

