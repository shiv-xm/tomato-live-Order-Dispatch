package com.tomato.evaluation;

import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.common.security.JwtService;
import com.tomato.common.security.UserRole;
import com.tomato.config.TomatoProperties;
import com.tomato.customer.Customer;
import com.tomato.customer.CustomerRepository;
import com.tomato.location.RiderLocationService;
import com.tomato.restaurant.Restaurant;
import com.tomato.restaurant.RestaurantRepository;
import com.tomato.rider.AvailabilityStatus;
import com.tomato.rider.Rider;
import com.tomato.rider.RiderRepository;
import com.tomato.user.User;
import com.tomato.user.UserRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/eval")
@Tag(name = "Evaluation", description = "Evaluation harness actor provisioning (enabled only when EVAL_ENABLED=true)")
public class EvalController {

    private final boolean evalEnabled;
    private final UserRepository userRepository;
    private final CustomerRepository customerRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;
    private final RiderLocationService locationService;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public EvalController(
            TomatoProperties properties,
            UserRepository userRepository,
            CustomerRepository customerRepository,
            RestaurantRepository restaurantRepository,
            RiderRepository riderRepository,
            RiderLocationService locationService,
            PasswordEncoder passwordEncoder,
            JwtService jwtService
    ) {
        this.evalEnabled = properties.eval() != null && properties.eval().enabled();
        this.userRepository = userRepository;
        this.customerRepository = customerRepository;
        this.restaurantRepository = restaurantRepository;
        this.riderRepository = riderRepository;
        this.locationService = locationService;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    public record NearLocation(
            @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double lat,
            @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double lng
    ) {
    }

    public record EvalActorsRequest(
            @Min(0) @Max(500) int riders,
            @Min(0) @Max(100) int restaurants,
            @Min(0) @Max(500) int customers,
            @NotNull @Valid NearLocation near,
            @Min(1) @Max(10) Integer rider_capacity
    ) {
    }

    public record RiderActor(String id, String token, int capacity) {
    }

    public record SimpleActor(String id, String token) {
    }

    public record EvalActorsResponse(
            List<RiderActor> riders,
            List<SimpleActor> restaurants,
            List<SimpleActor> customers
    ) {
    }

    @PostMapping("/actors")
    @Transactional
    @Operation(summary = "Provision real DB riders, restaurants, and customers with valid JWTs and Redis GEO locations")
    public EvalActorsResponse createActors(@Valid @RequestBody EvalActorsRequest request) {
        if (!evalEnabled) {
            throw new ResourceNotFoundException("Evaluation endpoint is disabled");
        }

        int capacity = request.rider_capacity() != null ? request.rider_capacity() : 1;
        String batchTag = UUID.randomUUID().toString().substring(0, 8);
        String sharedHash = passwordEncoder.encode(UUID.randomUUID().toString());
        Instant now = Instant.now();

        List<RiderActor> riderActors = new ArrayList<>(request.riders());
        for (int i = 0; i < request.riders(); i++) {
            String email = "eval-rider-" + batchTag + "-" + i + "@tomato.local";
            User user = userRepository.save(new User("Eval Rider " + i, email, sharedHash, UserRole.RIDER));
            Rider rider = riderRepository.save(new Rider(user, capacity, AvailabilityStatus.ONLINE, now));

            // Spread riders deterministically within ~1 km of target coordinate
            double angle = (i * 2.399963229728653); // golden angle
            double radiusDeg = 0.001 + ((i % 20) * 0.0004);
            double rLat = request.near().lat() + radiusDeg * Math.cos(angle);
            double rLng = request.near().lng() + radiusDeg * Math.sin(angle);
            locationService.registerInitialLocation(rider.getId(), rLat, rLng, now);

            String token = jwtService.generateToken(user.getId(), user.getEmail(), UserRole.RIDER, rider.getId());
            riderActors.add(new RiderActor(rider.getId().toString(), token, capacity));
        }

        List<SimpleActor> restaurantActors = new ArrayList<>(request.restaurants());
        for (int i = 0; i < request.restaurants(); i++) {
            String email = "eval-rest-" + batchTag + "-" + i + "@tomato.local";
            User user = userRepository.save(new User("Eval Rest Owner " + i, email, sharedHash, UserRole.RESTAURANT));
            double offset = (i - request.restaurants() / 2.0) * 0.002;
            Restaurant restaurant = restaurantRepository.save(new Restaurant(
                    user,
                    "Eval Restaurant " + batchTag + "-" + i,
                    "Eval Street " + i,
                    request.near().lat() + offset,
                    request.near().lng() + offset
            ));
            String token = jwtService.generateToken(user.getId(), user.getEmail(), UserRole.RESTAURANT, restaurant.getId());
            restaurantActors.add(new SimpleActor(restaurant.getId().toString(), token));
        }

        List<SimpleActor> customerActors = new ArrayList<>(request.customers());
        for (int i = 0; i < request.customers(); i++) {
            String email = "eval-cust-" + batchTag + "-" + i + "@tomato.local";
            User user = userRepository.save(new User("Eval Customer " + i, email, sharedHash, UserRole.CUSTOMER));
            Customer customer = customerRepository.save(new Customer(user, null));
            String token = jwtService.generateToken(user.getId(), user.getEmail(), UserRole.CUSTOMER, customer.getId());
            customerActors.add(new SimpleActor(customer.getId().toString(), token));
        }

        return new EvalActorsResponse(riderActors, restaurantActors, customerActors);
    }
}

