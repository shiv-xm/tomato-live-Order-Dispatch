package com.tomato.auth;

import com.tomato.auth.dto.AuthResponse;
import com.tomato.auth.dto.LoginRequest;
import com.tomato.auth.dto.MeResponse;
import com.tomato.auth.dto.RegisterRequest;
import com.tomato.common.exception.BadRequestException;
import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.common.exception.UnauthorizedException;
import com.tomato.common.security.AuthenticatedUser;
import com.tomato.common.security.JwtService;
import com.tomato.common.security.UserRole;
import com.tomato.customer.Customer;
import com.tomato.customer.CustomerRepository;
import com.tomato.restaurant.Restaurant;
import com.tomato.restaurant.RestaurantRepository;
import com.tomato.rider.AvailabilityStatus;
import com.tomato.rider.Rider;
import com.tomato.rider.RiderRepository;
import com.tomato.user.User;
import com.tomato.user.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final CustomerRepository customerRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(
            UserRepository userRepository,
            CustomerRepository customerRepository,
            RestaurantRepository restaurantRepository,
            RiderRepository riderRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService
    ) {
        this.userRepository = userRepository;
        this.customerRepository = customerRepository;
        this.restaurantRepository = restaurantRepository;
        this.riderRepository = riderRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (request.role() == UserRole.ADMIN) {
            throw new ForbiddenException("Self-registration as ADMIN is not permitted");
        }
        String normalizedEmail = request.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("EMAIL_EXISTS", "An account with this email already exists");
        }

        User user = userRepository.save(new User(
                request.name().trim(),
                normalizedEmail,
                passwordEncoder.encode(request.password()),
                request.role()
        ));

        UUID actorId = createDomainProfile(user, request);
        String token = jwtService.generateToken(user.getId(), user.getEmail(), user.getRole(), actorId);
        return new AuthResponse(
                token,
                "Bearer",
                jwtService.getExpirationSeconds(),
                user.getId(),
                actorId,
                user.getName(),
                user.getEmail(),
                user.getRole()
        );
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new UnauthorizedException("INVALID_CREDENTIALS", "Invalid email or password"));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Invalid email or password");
        }

        UUID actorId = resolveActorId(user);
        String token = jwtService.generateToken(user.getId(), user.getEmail(), user.getRole(), actorId);
        return new AuthResponse(
                token,
                "Bearer",
                jwtService.getExpirationSeconds(),
                user.getId(),
                actorId,
                user.getName(),
                user.getEmail(),
                user.getRole()
        );
    }

    @Transactional(readOnly = true)
    public MeResponse me(AuthenticatedUser principal) {
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        UUID actorId = principal.actorId() != null ? principal.actorId() : resolveActorId(user);
        return new MeResponse(
                user.getId(),
                actorId,
                user.getName(),
                user.getEmail(),
                user.getRole(),
                user.getCreatedAt()
        );
    }

    private UUID createDomainProfile(User user, RegisterRequest request) {
        return switch (user.getRole()) {
            case CUSTOMER -> customerRepository.save(new Customer(user, request.phone())).getId();
            case RESTAURANT -> {
                if (request.latitude() == null || request.longitude() == null) {
                    throw new BadRequestException("latitude and longitude are required for RESTAURANT registration");
                }
                String restName = (request.restaurant_name() != null && !request.restaurant_name().isBlank())
                        ? request.restaurant_name().trim()
                        : user.getName();
                String address = (request.address() != null && !request.address().isBlank())
                        ? request.address().trim()
                        : "Address pending";
                yield restaurantRepository.save(
                        new Restaurant(user, restName, address, request.latitude(), request.longitude())
                ).getId();
            }
            case RIDER -> {
                int cap = request.capacity() != null ? request.capacity() : 1;
                yield riderRepository.save(new Rider(user, cap, AvailabilityStatus.OFFLINE, null)).getId();
            }
            case ADMIN -> null;
        };
    }

    private UUID resolveActorId(User user) {
        return switch (user.getRole()) {
            case CUSTOMER -> customerRepository.findByUserId(user.getId()).map(Customer::getId).orElse(null);
            case RESTAURANT -> restaurantRepository.findByUserId(user.getId()).map(Restaurant::getId).orElse(null);
            case RIDER -> riderRepository.findByUserId(user.getId()).map(Rider::getId).orElse(null);
            case ADMIN -> user.getId();
        };
    }
}

