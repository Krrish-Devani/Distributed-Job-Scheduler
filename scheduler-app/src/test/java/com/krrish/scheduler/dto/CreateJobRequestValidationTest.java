package com.krrish.scheduler.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.krrish.scheduler.entity.ScheduleType;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Checks that the Bean Validation annotations on the request records are wired correctly. */
class CreateJobRequestValidationTest {

  private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

  private static ScheduleRequest manualSchedule() {
    return new ScheduleRequest(ScheduleType.MANUAL, null, null, null, null);
  }

  private static CreateJobRequest request(
      String name, Integer maxAttempts, Integer timeoutSeconds, ScheduleRequest schedule) {
    return new CreateJobRequest(name, "LOG", Map.of(), maxAttempts, timeoutSeconds, schedule);
  }

  private Set<String> invalidFields(CreateJobRequest request) {
    Set<ConstraintViolation<CreateJobRequest>> violations = validator.validate(request);
    return violations.stream()
        .map(violation -> violation.getPropertyPath().toString())
        .collect(Collectors.toSet());
  }

  @Test
  void validRequest_hasNoViolations() {
    assertThat(invalidFields(request("daily-report", 5, 300, manualSchedule()))).isEmpty();
  }

  @Test
  void optionalNumbers_mayBeLeftOut() {
    assertThat(invalidFields(request("daily-report", null, null, manualSchedule()))).isEmpty();
  }

  @Test
  void blankName_isRejected() {
    assertThat(invalidFields(request("  ", 5, 300, manualSchedule()))).containsExactly("name");
  }

  @Test
  void tooLongName_isRejected() {
    String name = "x".repeat(201);

    assertThat(invalidFields(request(name, 5, 300, manualSchedule()))).containsExactly("name");
  }

  @Test
  void maxAttemptsOutsideTheRange_isRejected() {
    assertThat(invalidFields(request("a", 0, 300, manualSchedule())))
        .containsExactly("maxAttempts");
    assertThat(invalidFields(request("a", 21, 300, manualSchedule())))
        .containsExactly("maxAttempts");
  }

  @Test
  void zeroTimeout_isRejected() {
    assertThat(invalidFields(request("a", 5, 0, manualSchedule())))
        .containsExactly("timeoutSeconds");
  }

  @Test
  void missingSchedule_isRejected() {
    assertThat(invalidFields(request("a", 5, 300, null))).containsExactly("schedule");
  }

  @Test
  void scheduleWithoutAType_isRejectedWithTheNestedPath() {
    ScheduleRequest noType = new ScheduleRequest(null, null, null, null, null);

    assertThat(invalidFields(request("a", 5, 300, noType))).containsExactly("schedule.type");
  }
}
