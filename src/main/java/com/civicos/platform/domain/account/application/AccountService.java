package com.civicos.platform.domain.account.application;

import com.civicos.platform.common.exception.CivicOSException;
import com.civicos.platform.common.exception.ErrorCode;
import com.civicos.platform.domain.account.domain.AuthToken;
import com.civicos.platform.domain.account.domain.OfficerWards;
import com.civicos.platform.domain.account.domain.AuthTokenRepository;
import com.civicos.platform.domain.account.domain.Role;
import com.civicos.platform.domain.account.domain.User;
import com.civicos.platform.domain.account.domain.UserRepository;
import com.civicos.platform.domain.department.domain.Department;
import com.civicos.platform.domain.department.domain.DepartmentRepository;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

@Slf4j
@Service
public class AccountService {

    private static final String DEMO_DOMAIN = "@demo.civicos.test";
    private static final int MAX_EMAIL_LENGTH = 255;
    private static final int MAX_DISPLAY_NAME_LENGTH = 100;
    private static final int MIN_PASSWORD_LENGTH = 10;
    // BCrypt ignores everything after 72 bytes
    private static final int MAX_PASSWORD_BYTES = 72;
    private static final int TOKEN_BYTES = 32;
    private static final Pattern EMAIL = Pattern.compile("[^\\s\\p{Cntrl}@]+@[^\\s\\p{Cntrl}@]+");
    private static final String EMAIL_CONSTRAINT = "uq_users_email";

    private final UserRepository userRepository;
    private final AuthTokenRepository authTokenRepository;
    private final DepartmentRepository departmentRepository;
    private final OfficerWards officerWards;
    private final PasswordEncoder passwordEncoder;
    private final Duration tokenTtl;
    private final SecureRandom secureRandom = new SecureRandom();
    // Checked when the email is unknown, so both login failures take about the same time
    private final String unknownUserHash;

    public AccountService(UserRepository userRepository,
                          AuthTokenRepository authTokenRepository,
                          DepartmentRepository departmentRepository,
                          OfficerWards officerWards,
                          PasswordEncoder passwordEncoder,
                          @Value("${civicos.auth.token-ttl:PT12H}") Duration tokenTtl) {
        this.userRepository = userRepository;
        this.authTokenRepository = authTokenRepository;
        this.departmentRepository = departmentRepository;
        this.officerWards = officerWards;
        this.passwordEncoder = passwordEncoder;
        this.tokenTtl = tokenTtl;
        this.unknownUserHash = passwordEncoder.encode("unknown-user");
    }

    public UserResponse register(RegisterRequest request) {
        refuseDemoAddress(request.email());
        return create(request.email(), request.password(), request.displayName(), Role.CITIZEN, null);
    }

    // Deliberately not transactional, like create, so a duplicate email stays a 409
    public UserResponse createOfficer(CreateOfficerRequest request) {
        Department department = departmentRepository.findByCode(validDepartmentCode(request.departmentCode()))
                .orElseThrow(() -> new CivicOSException(ErrorCode.DEPARTMENT_NOT_FOUND));
        refuseDemoAddress(request.email());
        // Checked before the account exists, so a bad ward leaves nothing behind
        List<String> wards = request.wardCodes();
        Set<String> known = officerWards.allCodes();
        if (wards == null || wards.isEmpty() || !wards.stream().allMatch(w -> w != null && known.contains(w))) {
            throw invalid("Choose at least one known ward");
        }
        UserResponse officer = create(
                request.email(), request.password(), request.displayName(), Role.OFFICER, department.getId());
        officerWards.replace(officer.id(), wards);
        return officer;
    }

    public UserResponse create(String email, String password, String displayName, Role role, Long departmentId) {
        User user = new User();
        user.setEmail(validEmail(email));
        user.setDisplayName(validDisplayName(displayName));
        user.setPasswordHash(passwordEncoder.encode(validPassword(password)));
        user.setRole(role);
        user.setDepartmentId(departmentId);

        try {
            // The unique constraint decides, so two simultaneous requests cannot both succeed
            user = userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            if (isDuplicateEmail(e)) {
                throw new CivicOSException(ErrorCode.EMAIL_ALREADY_REGISTERED);
            }
            throw e;
        }

        log.info("Account created: id={} role={}", user.getId(), role);
        return UserResponse.from(user);
    }

    @Transactional
    public LoginResponse login(LoginRequest request) {
        if (request.email() == null || request.password() == null) {
            throw invalid("Email and password are required");
        }
        if (exceedsPasswordBytes(request.password())) {
            throw new CivicOSException(ErrorCode.INVALID_CREDENTIALS);
        }

        Optional<User> found = userRepository.findByEmail(normaliseEmail(request.email()));
        String hash = found.map(User::getPasswordHash).orElse(unknownUserHash);
        if (!passwordEncoder.matches(request.password(), hash) || found.isEmpty()) {
            throw new CivicOSException(ErrorCode.INVALID_CREDENTIALS);
        }
        User user = found.get();

        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        AuthToken token = new AuthToken();
        token.setUser(user);
        token.setTokenHash(sha256Hex(rawToken));
        token.setExpiresAt(Instant.now().plus(tokenTtl).truncatedTo(ChronoUnit.MICROS));
        authTokenRepository.save(token);

        return new LoginResponse(rawToken, token.getExpiresAt(), UserResponse.from(user));
    }

    @Transactional(readOnly = true)
    public UserResponse get(Long userId) {
        return userRepository.findById(userId)
                .map(UserResponse::from)
                .orElseThrow(() -> new CivicOSException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    @Transactional
    public void logout(String rawToken) {
        findToken(rawToken)
                .filter(token -> token.getRevokedAt() == null)
                .ifPresent(token -> token.setRevokedAt(Instant.now()));
    }

    @Transactional(readOnly = true)
    public Optional<AuthUser> authenticate(String rawToken) {
        return findToken(rawToken)
                .filter(token -> token.isActiveAt(Instant.now()))
                .map(AuthToken::getUser)
                .map(user -> new AuthUser(user.getId(), user.getEmail(), user.getRole(), user.getDepartmentId()));
    }

    private Optional<AuthToken> findToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        return authTokenRepository.findByTokenHash(sha256Hex(rawToken));
    }

    // Reserved for the seeded demo accounts, so nobody can claim one first
    private static void refuseDemoAddress(String email) {
        if (email != null && normaliseEmail(email).endsWith(DEMO_DOMAIN)) {
            throw invalid("That email domain is reserved");
        }
    }

    private static String normaliseEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static String validEmail(String email) {
        String normalised = email == null ? "" : normaliseEmail(email);
        if (normalised.length() > MAX_EMAIL_LENGTH || !EMAIL.matcher(normalised).matches()) {
            throw invalid("A valid email address is required");
        }
        return normalised;
    }

    private static String validDisplayName(String displayName) {
        String name = displayName == null ? "" : displayName.strip();
        if (name.isEmpty() || name.length() > MAX_DISPLAY_NAME_LENGTH
                || name.chars().anyMatch(Character::isISOControl)) {
            throw invalid("Display name is required and must be at most " + MAX_DISPLAY_NAME_LENGTH + " characters");
        }
        return name;
    }

    private static String validDepartmentCode(String departmentCode) {
        if (departmentCode == null || departmentCode.isBlank()
                || departmentCode.chars().anyMatch(Character::isISOControl)) {
            throw invalid("A department code is required");
        }
        return departmentCode.strip();
    }

    private static String validPassword(String password) {
        if (password == null || password.codePointCount(0, password.length()) < MIN_PASSWORD_LENGTH) {
            throw invalid("Password must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }
        if (exceedsPasswordBytes(password)) {
            throw invalid("Password must be at most " + MAX_PASSWORD_BYTES + " bytes");
        }
        return password;
    }

    private static boolean exceedsPasswordBytes(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES;
    }

    private static CivicOSException invalid(String message) {
        return new CivicOSException(ErrorCode.VALIDATION_FAILED, message);
    }

    private static boolean isDuplicateEmail(DataIntegrityViolationException e) {
        return e.getCause() instanceof ConstraintViolationException violation
                && EMAIL_CONSTRAINT.equalsIgnoreCase(violation.getConstraintName());
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
