package org.rallyboro.staffing;

import static org.rallyboro.staffing.DomainException.require;
import static org.rallyboro.staffing.StaffingService.text;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.ShiftEntity;
import org.rallyboro.staffing.Models.Answer;
import org.rallyboro.staffing.Models.AnswerInput;
import org.rallyboro.staffing.Models.Question;
import org.rallyboro.staffing.Models.QuestionKind;
import tools.jackson.databind.ObjectMapper;

final class Questions {
  private static final ObjectMapper JSON = new ObjectMapper();

  static List<Question> read(String json) {
    return List.of(JSON.readValue(json, Question[].class));
  }

  static List<Answer> answers(String json) {
    return List.of(JSON.readValue(json, Answer[].class));
  }

  static String define(String existing, List<Question> input) {
    if (input == null) {
      return existing;
    }
    require(input.size() <= 10, DomainErrorCode.INVALID_INPUT, "Use up to ten questions per job or shift.");
    var old = read(existing);
    var seen = new HashSet<UUID>();
    var result = new ArrayList<Question>();
    for (var question : input) {
      String prompt = text(question.prompt(), 250, true);
      boolean choice = question.kind() == QuestionKind.SINGLE_CHOICE || question.kind() == QuestionKind.MULTIPLE_CHOICE;
      var options = question.choices().stream().map(o -> text(o, 100, true)).toList();
      require(
          choice
              ? options.size() >= 2 && options.size() <= 20 && Set.copyOf(options).size() == options.size()
              : options.isEmpty(),
          DomainErrorCode.INVALID_INPUT,
          "Provide 2–20 distinct options for choice questions only.");
      require(question.id() == null || seen.add(question.id()), DomainErrorCode.INVALID_INPUT, "Duplicate question.");
      // An edit changes identity, so a previously submitted answer can never match a new prompt.
      var normalized = new Question(question.id(), prompt, question.kind(), options);
      result.add(
          old.contains(normalized) ? normalized : new Question(UUID.randomUUID(), prompt, question.kind(), options));
    }
    return JSON.writeValueAsString(result);
  }

  static Map<UUID, Question> forShift(ShiftEntity shift) {
    var questions = new HashMap<UUID, Question>();
    for (var question : read(shift.getJob().getQuestions())) {
      questions.put(question.id(), question);
    }
    for (var question : read(shift.getQuestions())) {
      questions.put(question.id(), question);
    }
    return questions;
  }

  static String fingerprint(List<AnswerInput> input) {
    return input == null || input.isEmpty() ? "" : JSON.writeValueAsString(input);
  }

  static String capture(ShiftEntity shift, List<AnswerInput> input) {
    if (input == null || input.isEmpty()) {
      return "[]";
    }
    var questions = forShift(shift);
    var result = new ArrayList<Answer>();
    for (var answer : input) {
      var question = questions.remove(answer.questionId());
      require(question != null, DomainErrorCode.INVALID_INPUT, "Questions changed. Reload and review the questions.");
      var values = answer.values();
      require(
          !values.isEmpty()
              && values.size() <= 20
              && (values.size() == 1 || question.kind() == QuestionKind.MULTIPLE_CHOICE)
              && Set.copyOf(values).size() == values.size(),
          DomainErrorCode.INVALID_INPUT,
          "Check your selections.");
      for (String value : values) {
        require(valid(question, value), DomainErrorCode.INVALID_INPUT, "Check the format of your answer.");
      }
      result.add(new Answer(question.id(), question.prompt(), values));
    }
    return JSON.writeValueAsString(result);
  }

  private static boolean valid(Question question, String value) {
    if (value.isBlank() || value.length() > 2000) {
      return false;
    }
    try {
      return switch (question.kind()) {
        case YES_NO -> value.equals("Yes") || value.equals("No");
        case SHORT_TEXT -> value.length() <= 250;
        case LONG_TEXT -> true;
        case SINGLE_CHOICE, MULTIPLE_CHOICE -> question.choices().contains(value);
        case NUMBER -> {
          if (value.length() > 50) {
            yield false;
          }
          new BigDecimal(value);
          yield true;
        }
        case DATE -> value.length() == 10 && LocalDate.parse(value).toString().equals(value);
      };
    } catch (NumberFormatException | DateTimeParseException e) {
      return false;
    }
  }
}
