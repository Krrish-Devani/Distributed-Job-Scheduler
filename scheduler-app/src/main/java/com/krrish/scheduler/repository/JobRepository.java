package com.krrish.scheduler.repository;

import com.krrish.scheduler.entity.Job;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JobRepository extends JpaRepository<Job, UUID> {

  Optional<Job> findByName(String name);

  boolean existsByName(String name);

  Page<Job> findByEnabled(boolean enabled, Pageable pageable);
}
