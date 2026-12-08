package com.possystem.backend.auth.service.impl;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.possystem.backend.auth.dto.*;
import com.possystem.backend.auth.entity.InvalidatedToken;
import com.possystem.backend.auth.repository.InvalidatedTokenRepository;
import com.possystem.backend.auth.service.JwtValidationCacheService;
import com.possystem.backend.auth.service.AuthenticationService;
import org.springframework.beans.factory.annotation.Autowired;
import com.possystem.backend.common.enums.UserStatus;
import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.shift.service.PosTerminalSessionService;
import com.possystem.backend.user.entity.User;
import com.possystem.backend.user.repository.UserRepository;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.NonFinal;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.StringJoiner;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class AuthenticationServiceImpl implements AuthenticationService {
    UserRepository userRepository;
    InvalidatedTokenRepository invalidatedTokenRepository;
    PasswordEncoder passwordEncoder;
    PosTerminalSessionService posTerminalSessionService;

    @NonFinal
    @Autowired(required = false)
    JwtValidationCacheService jwtValidationCacheService;

    private static final String DUMMY_BCRYPT_HASH = "$2a$10$7EqJtq98hPqEX7fNZaFWoOHiJ4kQ4m3nZ7jM4mW7c1L/m2N2G5G2K";

    @NonFinal
    @Value("${jwt.signerKey}") // goi tu yaml
    protected String signerKey;

    @NonFinal
    @Value("${jwt.valid-duration}") // goi tu yaml
    protected long validDuration;

    @NonFinal
    @Value("${jwt.refreshable-duration}") // goi tu yaml
    protected long refreshableDuration;

    // Xác thực token và kiểm tra tính hợp lệ
    public IntrospectResponse introspect(IntrospectRequest request) {
        String token = request != null ? request.getToken() : null;
        if (token == null || token.isBlank()) {
            return IntrospectResponse.builder().valid(false).build();
        }

        try {
            SignedJWT signedJWT = verifyToken(token, false);
            String username = signedJWT.getJWTClaimsSet().getSubject();
            if (username == null || username.isBlank()) {
                return IntrospectResponse.builder().valid(false).build();
            }
            var user = userRepository.findByUsername(username).orElse(null);
            if (user == null || (user.getStatus() != null && user.getStatus() != UserStatus.ACTIVE)) {
                return IntrospectResponse.builder().valid(false).build();
            }
            if (user.getPasswordChangedAt() != null) {
                long userPwdTs = user.getPasswordChangedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                Object pwdTsObj = signedJWT.getJWTClaimsSet().getClaim("pwd_ts");
                long tokenPwdTs = (pwdTsObj instanceof Number number) ? number.longValue() : 0L;
                if (tokenPwdTs < (userPwdTs - 1000)) {
                    return IntrospectResponse.builder().valid(false).build();
                }
            }
        } catch (Exception e) {
            return IntrospectResponse.builder().valid(false).build();
        }
        return IntrospectResponse.builder().valid(true).build();
    }

    // Xác thực user và tạo JWT nếu hợp lệ
    public AuthenticationResponse authenticate(AuthenticationRequest request) {
        var userOpt = userRepository.findByUsername(request.getUsername());
        if (userOpt.isEmpty()) {
            // Equalize BCrypt timing and prevent username enumeration
            passwordEncoder.matches(request.getPassword(), DUMMY_BCRYPT_HASH);
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Sai tên đăng nhập hoặc mật khẩu. Vui lòng kiểm tra lại!");
        }

        var user = userOpt.get();
        boolean authenticated = passwordEncoder.matches(request.getPassword(), user.getPassword());
        if (!authenticated) {
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Sai tên đăng nhập hoặc mật khẩu. Vui lòng kiểm tra lại!");
        }

        if (user.getStatus() != null && user.getStatus() != UserStatus.ACTIVE) {
            log.warn("Login attempt for deactivated user: {}", request.getUsername());
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Sai tên đăng nhập hoặc mật khẩu. Vui lòng kiểm tra lại!");
        }

        GeneratedToken accessTokenData = generateAccessTokenData(user);

        // Chặn 2 tài khoản cùng đăng nhập một quầy POS
        if (posTerminalSessionService != null) {
            boolean isDashboardUser = hasDashboardRole(user);
            boolean explicitPosLogin = Boolean.TRUE.equals(request.getPosLogin());
            if (!isDashboardUser || explicitPosLogin) {
                posTerminalSessionService.acquireForLogin(
                        user,
                        request.getTerminalId(),
                        accessTokenData.jti(),
                        accessTokenData.expiresAt()
                );
            }
        }

        var token = accessTokenData.token();
        var refreshToken = generateRefreshToken(user);

        return AuthenticationResponse.builder()
                .token(token)
                .refreshToken(refreshToken)
                .authenticated(true).build();
    }

    private boolean hasDashboardRole(User user) {
        if (user == null || CollectionUtils.isEmpty(user.getRoles())) {
            return false;
        }
        return user.getRoles().stream()
                .map(r -> r.getName() != null ? r.getName().toUpperCase() : "")
                .anyMatch(name -> name.equals("ADMIN") || name.equals("MANAGE"));
    }

    // Đăng xuất và vô hiệu hóa token + giải phóng khóa quầy POS của token này (chỉ sau khi verify chữ ký JWT)
    public void logout(LogoutRequest request) throws ParseException, JOSEException {
        if (request == null) {
            return;
        }
        if (request.getToken() != null && !request.getToken().isBlank()) {
            String verifiedJti = invalidateSingleToken(request.getToken(), false);
            if (posTerminalSessionService != null && verifiedJti != null) {
                posTerminalSessionService.releaseByTokenJti(verifiedJti);
            }
        }
        if (request.getRefreshToken() != null && !request.getRefreshToken().isBlank()) {
            invalidateSingleToken(request.getRefreshToken(), true);
        }
    }

    private String invalidateSingleToken(String token, boolean isRefresh) {
        try {
            var signToken = verifyToken(token, isRefresh);
            String jit = signToken.getJWTClaimsSet().getJWTID();
            Date expiryTime = signToken.getJWTClaimsSet().getExpirationTime();

            InvalidatedToken invalidatedToken = InvalidatedToken.builder().id(jit).expiryTime(expiryTime).build();

            invalidatedTokenRepository.save(invalidatedToken);
            if (jwtValidationCacheService != null) {
                jwtValidationCacheService.markTokenRevoked(jit, expiryTime);
            }
            return jit;
        } catch (AppException exception) {
            log.info("Token already invalid or expired");
        } catch (Exception exception) {
            log.warn("Failed to invalidate token during logout", exception);
        }
        return null;
    }

    // Xác minh JWT
    private SignedJWT verifyToken(String token, boolean isRefresh) throws JOSEException, ParseException {
        if (token == null || token.isBlank()) {
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Thiếu token xác thực");
        }
        JWSVerifier verifier = new MACVerifier(signerKey.getBytes(StandardCharsets.UTF_8));
        SignedJWT signedJWT = SignedJWT.parse(token);
        JWTClaimsSet claims = signedJWT.getJWTClaimsSet();

        Date expiryTime;
        if (isRefresh) {
            Date issueTime = claims.getIssueTime();
            if (issueTime == null) {
                throw new AppException(ErrorCode.UNAUTHENTICATED, "Token thiếu thông tin thời gian phát hành");
            }
            expiryTime = new Date(issueTime.toInstant().plus(refreshableDuration, ChronoUnit.SECONDS).toEpochMilli());
        } else {
            expiryTime = claims.getExpirationTime();
        }

        var verified = signedJWT.verify(verifier);
        if (!(verified && expiryTime != null && expiryTime.after(new Date())))
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Phiên đăng nhập đã hết hạn hoặc token không hợp lệ");

        String jti = claims.getJWTID();
        if (jti == null || jti.isBlank()) {
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Token thiếu định danh hợp lệ (jti)");
        }
        boolean revoked = jwtValidationCacheService != null
                ? jwtValidationCacheService.isTokenRevoked(jti, invalidatedTokenRepository)
                : invalidatedTokenRepository.existsById(jti);
        if (revoked) {
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Phiên đăng nhập đã bị đăng xuất hoặc vô hiệu hóa");
        }

        // Validate required token_type claim
        Object tokenTypeObj = claims.getClaim("token_type");
        if (tokenTypeObj == null) {
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Token thiếu thông tin loại token");
        }
        String tokenType = tokenTypeObj.toString();
        if (isRefresh && !"REFRESH".equalsIgnoreCase(tokenType)) {
            log.warn("Attempt to use non-refresh token (type: {}) for refresh", tokenType);
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Token không phải là Refresh Token hợp lệ");
        } else if (!isRefresh && "REFRESH".equalsIgnoreCase(tokenType)) {
            log.warn("Attempt to use refresh token as access token");
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Không thể sử dụng Refresh Token thay cho Access Token");
        }

        return signedJWT;
    }

    // Làm mới token
    public AuthenticationResponse refreshToken(RefreshRequest request) throws ParseException, JOSEException {
        String rawRefreshToken = (request != null && request.getToken() != null && !request.getToken().isBlank())
                ? request.getToken()
                : (request != null ? request.getRefreshToken() : null);
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Thiếu Refresh Token");
        }
        var signedJWT = verifyToken(rawRefreshToken, true);

        var jit = signedJWT.getJWTClaimsSet().getJWTID();
        var expiryTime = signedJWT.getJWTClaimsSet().getExpirationTime();
        var username = signedJWT.getJWTClaimsSet().getSubject();

        var user = userRepository.findByUsername(username)
                .orElseThrow(() -> new AppException(ErrorCode.UNAUTHENTICATED, "Tài khoản không còn tồn tại để gia hạn phiên đăng nhập"));

        if (user.getStatus() != null && user.getStatus() != UserStatus.ACTIVE) {
            log.warn("Refresh token attempt for deactivated user: {}", username);
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Tài khoản của bạn đã bị vô hiệu hóa hoặc ngừng hoạt động");
        }

        if (user.getPasswordChangedAt() != null) {
            long userPwdTs = user.getPasswordChangedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            Object pwdTsObj = signedJWT.getJWTClaimsSet().getClaim("pwd_ts");
            long tokenPwdTs = (pwdTsObj instanceof Number number) ? number.longValue() : 0L;
            if (tokenPwdTs < (userPwdTs - 1000)) {
                log.warn("Refresh rejected: token invalidated due to password change for user {}", username);
                throw new AppException(ErrorCode.UNAUTHENTICATED, "Phiên đăng nhập đã hết hiệu lực do tài khoản vừa đổi mật khẩu");
            }
        }

        InvalidatedToken invalidatedToken = InvalidatedToken.builder().id(jit).expiryTime(expiryTime).build();

        invalidatedTokenRepository.save(invalidatedToken);
        if (jwtValidationCacheService != null) {
            jwtValidationCacheService.markTokenRevoked(jit, expiryTime);
        }

        GeneratedToken accessTokenData = generateAccessTokenData(user);
        if (posTerminalSessionService != null) {
            posTerminalSessionService.refreshActiveSessionsForUser(
                    user.getUsername(),
                    accessTokenData.jti(),
                    accessTokenData.expiresAt());
        }
        var refreshToken = generateRefreshToken(user);
        return AuthenticationResponse.builder()
                .token(accessTokenData.token())
                .refreshToken(refreshToken)
                .authenticated(true)
                .build();
    }

    private String generateRefreshToken(User user) {
        JWSHeader header = new JWSHeader(JWSAlgorithm.HS512);

        Instant now = Instant.now();
        Instant refreshExpiry = now.plus(refreshableDuration, ChronoUnit.SECONDS);
        long pwdTs = user.getPasswordChangedAt() != null
                ? user.getPasswordChangedAt().atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                : 0L;

        JWTClaimsSet jwtClaimsSet = new JWTClaimsSet.Builder()
                .subject(user.getUsername())
                .issuer("backend.com")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(refreshExpiry)) // 🔥 đúng duration
                .jwtID(UUID.randomUUID().toString())
                .claim("token_type", "REFRESH")
                .claim("pwd_ts", pwdTs)
                .claim("scope", buildScope(user))
                .build();

        Payload payload = new Payload(jwtClaimsSet.toJSONObject());
        JWSObject jwsObject = new JWSObject(header, payload);

        try {
            jwsObject.sign(new MACSigner(signerKey.getBytes(StandardCharsets.UTF_8)));
            return jwsObject.serialize();
        } catch (JOSEException e) {
            log.error("Cannot create refresh token", e);
            throw new AppException(ErrorCode.TOKEN_GENERATION_FAILED);
        }
    }

    private String generateToken(User user) {
        return generateAccessTokenData(user).token();
    }

    // Tạo access token kèm metadata jti & expiresAt để gắn vào phiên POS
    private GeneratedToken generateAccessTokenData(User user) {
        JWSHeader header = new JWSHeader(JWSAlgorithm.HS512);

        Instant now = Instant.now();
        Instant tokenExpiry = now.plus(validDuration, ChronoUnit.SECONDS);
        String jti = UUID.randomUUID().toString();
        long pwdTs = user.getPasswordChangedAt() != null
                ? user.getPasswordChangedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                : 0L;

        JWTClaimsSet jwtClaimsSet = new JWTClaimsSet.Builder()
                .subject(user.getUsername())
                .issuer("backend.com")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(tokenExpiry))
                .jwtID(jti)
                .claim("token_type", "ACCESS")
                .claim("pwd_ts", pwdTs)
                .claim("scope", buildScope(user))
                .build();

        Payload payload = new Payload(jwtClaimsSet.toJSONObject());
        JWSObject jwsObject = new JWSObject(header, payload);

        try {
            jwsObject.sign(new MACSigner(signerKey.getBytes(StandardCharsets.UTF_8)));
            LocalDateTime expiresAt = LocalDateTime.ofInstant(tokenExpiry, ZoneId.systemDefault());
            return new GeneratedToken(jwsObject.serialize(), jti, expiresAt);
        } catch (JOSEException e) {
            log.error("Cannot create token", e);
            throw new AppException(ErrorCode.TOKEN_GENERATION_FAILED);
        }
    }

    private record GeneratedToken(String token, String jti, LocalDateTime expiresAt) {}

    // Xây dựng danh sách quyền hạn của user
    private String buildScope(User user) {
        StringJoiner stringJoiner = new StringJoiner(" ");
        if (!CollectionUtils.isEmpty(user.getRoles())) {
            user.getRoles().forEach(role -> stringJoiner.add("ROLE_" + role.getName()));
        }
        return stringJoiner.toString();
    }
}
