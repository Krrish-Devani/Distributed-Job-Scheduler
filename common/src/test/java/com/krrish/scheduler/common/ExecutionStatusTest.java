package com.krrish.scheduler.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExecutionStatusTest {

  @Test
  void isTerminal_forFinishedStates_returnsTrue() {
    assertThat(ExecutionStatus.SUCCEEDED.isTerminal()).isTrue();
    assertThat(ExecutionStatus.DEAD.isTerminal()).isTrue();
    assertThat(ExecutionStatus.CANCELLED.isTerminal()).isTrue();
  }

  @Test
  void isTerminal_forActiveStates_returnsFalse() {
    assertThat(ExecutionStatus.QUEUED.isTerminal()).isFalse();
    assertThat(ExecutionStatus.RUNNING.isTerminal()).isFalse();
    assertThat(ExecutionStatus.RETRYING.isTerminal()).isFalse();
  }
}
