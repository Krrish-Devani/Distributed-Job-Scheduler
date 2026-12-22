package com.krrish.scheduler.repository;

import com.krrish.scheduler.entity.Schedule;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScheduleRepository extends JpaRepository<Schedule, UUID> {

  List<Schedule> findByJobId(UUID jobId);
}
