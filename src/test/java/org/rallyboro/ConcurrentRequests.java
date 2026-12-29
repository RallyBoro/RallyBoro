package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.rallyboro.staffing.DomainException;
import tools.jackson.databind.JsonNode;

final class ConcurrentRequests {
  private ConcurrentRequests() {}

  /** Start together, retain submission order, and never wait indefinitely for a stalled worker. */
  static <T> List<T> race(Callable<T> first, Callable<T> second) throws Exception {
    var start = new CyclicBarrier(2);
    var executor = Executors.newVirtualThreadPerTaskExecutor();
    try {
      var tasks = List.of(atBarrier(start, first), atBarrier(start, second));
      var results = executor.invokeAll(tasks, 20, TimeUnit.SECONDS);
      assertThat(results).as("Both requests must finish within 20 seconds").noneMatch(future -> future.isCancelled());
      return List.of(results.getFirst().get(), results.getLast().get());
    } finally {
      executor.shutdownNow();
      assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).as("Workers stopped").isTrue();
    }
  }

  private static <T> Callable<T> atBarrier(CyclicBarrier start, Callable<T> operation) {
    return () -> {
      start.await(10, TimeUnit.SECONDS);
      return operation.call();
    };
  }

  static boolean attempt(String expectedRejection, Runnable action) {
    try {
      action.run();
      return true;
    } catch (DomainException rejection) {
      assertThat(rejection.code()).isEqualTo(expectedRejection);
      return false;
    }
  }

  static void assertSingleWinner(List<JsonNode> responses, String operation, String rejectionCode) {
    assertThat(responses)
        .filteredOn(response -> !response.has("errors"))
        .singleElement()
        .satisfies(response ->
            assertThat(response.path("data").hasNonNull(operation)).as("Missing result for %s", operation).isTrue());
    assertThat(responses)
        .filteredOn(response -> response.has("errors"))
        .singleElement()
        .satisfies(response -> {
          assertThat(response.get("errors").size()).isEqualTo(1);
          assertThat(response.at("/errors/0/extensions/code").asString()).isEqualTo(rejectionCode);
        });
  }
}
