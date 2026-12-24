package ca.bc.gov.nrs.isp.service;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.util.ReflectionUtils;

/**
 * Asks each reference question once while one report is checked. The lines of a report repeat the
 * same few species, units, sizes and destinations, and all of them are checked as of one day, so
 * without this a large file asks the database the same questions thousands of times. It also means
 * that two identical lines always get the same answer, even if staff correct a reference table
 * while the report is being checked.
 *
 * Wrap the facts anew for every report, so no answer outlives the check it was asked for. A
 * question that fails throws what the facts threw, and nothing is remembered.
 */
final class RememberedAnswers {

  private RememberedAnswers() {}

  /**
   * The same facts, answering a repeated question from memory.
   *
   * @param factsType the interface the rules ask through, whose methods never answer null
   * @param facts what answers a question the first time
   */
  static <T> T of(Class<T> factsType, T facts) {
    Map<Question, Object> answers = new HashMap<>();
    return factsType.cast(
        Proxy.newProxyInstance(
            factsType.getClassLoader(),
            new Class<?>[] {factsType},
            (proxy, method, arguments) ->
                answers.computeIfAbsent(
                    new Question(method, List.of(arguments)),
                    question -> ReflectionUtils.invokeMethod(method, facts, arguments))));
  }

  private record Question(Method method, List<Object> arguments) {}
}
