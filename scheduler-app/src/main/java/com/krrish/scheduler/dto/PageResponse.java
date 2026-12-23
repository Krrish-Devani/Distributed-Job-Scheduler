package com.krrish.scheduler.dto;

import java.util.List;
import org.springframework.data.domain.Page;

/** Our own page format, so the JSON does not depend on Spring's internal Page classes. */
public record PageResponse<T>(
    List<T> items, int page, int size, long totalElements, int totalPages) {

  public static <T> PageResponse<T> from(Page<T> page) {
    return new PageResponse<>(
        page.getContent(),
        page.getNumber(),
        page.getSize(),
        page.getTotalElements(),
        page.getTotalPages());
  }
}
