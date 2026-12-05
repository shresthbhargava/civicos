package com.civicos.platform.domain.tracking;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TrackedComplaintRepository extends JpaRepository<TrackedComplaint, Long> {

    List<TrackedComplaint> findByUserIdOrderByIdDesc(Long userId);

    Optional<TrackedComplaint> findByIdAndUserId(Long id, Long userId);

    long countByUserId(Long userId);
}
