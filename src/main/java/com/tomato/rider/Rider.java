package com.tomato.rider;

import com.tomato.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "riders")
public class Rider {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(nullable = false)
    private int capacity = 1;

    @Column(name = "current_load", nullable = false)
    private int currentLoad = 0;

    @Enumerated(EnumType.STRING)
    @Column(name = "availability_status", nullable = false, length = 32)
    private AvailabilityStatus availabilityStatus = AvailabilityStatus.OFFLINE;

    @Column(name = "last_location_at")
    private Instant lastLocationAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected Rider() {
    }

    public Rider(User user, int capacity, AvailabilityStatus status, Instant lastLocationAt) {
        this.user = user;
        this.capacity = capacity;
        this.currentLoad = 0;
        this.availabilityStatus = status;
        this.lastLocationAt = lastLocationAt;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public User getUser() { return user; }
    public int getCapacity() { return capacity; }
    public int getCurrentLoad() { return currentLoad; }
    public AvailabilityStatus getAvailabilityStatus() { return availabilityStatus; }
    public Instant getLastLocationAt() { return lastLocationAt; }
    public Instant getCreatedAt() { return createdAt; }

    public void setAvailabilityStatus(AvailabilityStatus availabilityStatus) {
        this.availabilityStatus = availabilityStatus;
    }

    public void setLastLocationAt(Instant lastLocationAt) {
        this.lastLocationAt = lastLocationAt;
    }

    public void setCurrentLoad(int currentLoad) {
        this.currentLoad = currentLoad;
    }

    public boolean hasAvailableCapacity() {
        return currentLoad < capacity;
    }
}

