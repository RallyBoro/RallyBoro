import { useState } from "react";
import { client } from "../api";
import * as G from "../generated";
import { useLoad } from "../ui";
import { PlanningDialog } from "./PlanningDialog";

type Question = G.QuestionFieldsFragment;
type Kind = Question["kind"];
const kinds: Record<Kind, string> = {
  SHORT_TEXT: "Short text",
  LONG_TEXT: "Long text",
  YES_NO: "Yes or no",
  SINGLE_CHOICE: "Choose one",
  MULTIPLE_CHOICE: "Choose several",
  NUMBER: "Number",
  DATE: "Date",
};

export function QuestionEditor({
  questions = [],
  inherited = 0,
}: {
  questions?: Question[];
  inherited?: number;
}) {
  const [rows, setRows] = useState(() =>
    questions.map((q) => ({ ...q, key: q.id })),
  );
  return (
    <div className="question-stack">
      {inherited > 0 && (
        <small>
          Includes {inherited} job {inherited === 1 ? "question" : "questions"}.
          Add only shift-specific questions here.
        </small>
      )}
      {rows.length > 0 && (
        <small>
          Answers are optional and visible to event managers. Avoid sensitive
          information.
        </small>
      )}
      {rows.map((q, i) => (
        <fieldset key={q.key}>
          <legend>Question {i + 1}</legend>
          <input type="hidden" name="questionKey" value={q.key} />
          <input type="hidden" name={"id-" + q.key} value={q.id} />
          <label>
            Question text
            <input
              required
              name={"prompt-" + q.key}
              defaultValue={q.prompt}
              maxLength={250}
            />
          </label>
          <label>
            Answer format
            <select
              name={"kind-" + q.key}
              value={q.kind}
              onChange={(e) =>
                setRows(
                  rows.map((row) =>
                    row === q ? { ...row, kind: e.target.value as Kind } : row,
                  ),
                )
              }
            >
              {Object.entries(kinds).map(([kind, label]) => (
                <option key={kind} value={kind}>
                  {label}
                </option>
              ))}
            </select>
          </label>
          {q.kind.endsWith("_CHOICE") && (
            <label>
              Options, one per line
              <textarea
                required
                name={"choices-" + q.key}
                defaultValue={q.choices.join("\n")}
                placeholder="Enter 2–20 options"
              />
            </label>
          )}
          <button
            type="button"
            onClick={() => {
              setRows(rows.filter((row) => row !== q));
            }}
          >
            Remove question
          </button>
        </fieldset>
      ))}
      {rows.length < 10 && (
        <button
          type="button"
          onClick={() => {
            setRows([
              ...rows,
              {
                key: crypto.randomUUID(),
                id: "",
                prompt: "",
                kind: "SHORT_TEXT",
                choices: [],
              },
            ]);
          }}
        >
          Add a question
        </button>
      )}
    </div>
  );
}

export function readQuestions(form: FormData): G.QuestionInput[] {
  return form.getAll("questionKey").map((key) => ({
    id: String(form.get("id-" + key)) || null,
    prompt: String(form.get("prompt-" + key)),
    kind: String(form.get("kind-" + key)) as Kind,
    choices: String(form.get("choices-" + key) ?? "")
      .split("\n")
      .map((s) => s.trim())
      .filter(Boolean),
  }));
}

type Submit = (id: string, answers: G.AnswerInput[]) => Promise<void>;
export function useSignupQuestions(
  jobs: G.JobFieldsFragment[] | undefined,
  submit: Submit,
  returnKey?: string,
) {
  const [pending, setPending] = useState<{
    id: string;
    questions: Question[];
    name: string;
  }>();
  function signup(id: string) {
    for (const job of jobs ?? []) {
      const shift = job.shifts.find((s) => s.id === id);
      if (!shift) continue;
      const questions = [...(job.questions ?? []), ...(shift.questions ?? [])];
      if (questions.length) setPending({ id, questions, name: job.name });
      else void submit(id, []);
      return;
    }
  }
  const dialog = pending && (
    <AnswerForm
      {...pending}
      returnKey={returnKey}
      close={() => setPending(undefined)}
      confirm={(answers) => {
        setPending(undefined);
        void submit(pending.id, answers);
      }}
    />
  );
  return { signup, dialog };
}

function AnswerForm({
  id,
  name,
  questions,
  returnKey,
  close,
  confirm,
}: {
  id: string;
  name: string;
  questions: Question[];
  returnKey?: string;
  close: () => void;
  confirm: (answers: G.AnswerInput[]) => void;
}) {
  const previous = useLoad(
    async () =>
      returnKey
        ? (
            await client.request(G.GuestPreviousAnswersDocument, {
              shiftId: id,
              returnKey,
            })
          ).guestPreviousAnswers
        : (await client.request(G.PreviousAnswersDocument, { shiftId: id }))
            .previousAnswers,
    [id, returnKey],
  );
  return (
    <PlanningDialog title={"Sign up for " + name} close={close}>
      <p>These questions are optional. Event managers can see your answers.</p>
      {previous.loading ? (
        <p role="status">Checking for previous answers…</p>
      ) : (
        <form
          className="question-stack"
          onSubmit={(e) => {
            e.preventDefault();
            const form = new FormData(e.currentTarget);
            confirm(
              questions
                .map((q) => ({
                  questionId: q.id,
                  values: form
                    .getAll(q.id)
                    .map(String)
                    .filter((v) => v.trim()),
                }))
                .filter((a) => a.values.length),
            );
          }}
        >
          {previous.error && (
            <p>Previous answers could not be loaded. You can still sign up.</p>
          )}
          {!!previous.data?.length && (
            <p>Review or change your previous answers before confirming.</p>
          )}
          {questions.map((q) => (
            <AnswerField
              key={q.id}
              q={q}
              values={
                previous.data?.find((a) => a.questionId === q.id)?.values ?? []
              }
            />
          ))}
          <div className="action-row">
            <button className="primary">Confirm signup</button>
            <button type="button" onClick={() => confirm([])}>
              Sign up without answers
            </button>
          </div>
        </form>
      )}
    </PlanningDialog>
  );
}

function AnswerField({ q, values }: { q: Question; values: string[] }) {
  const props = { name: q.id, defaultValue: values[0] ?? "" };
  if (q.kind === "MULTIPLE_CHOICE")
    return (
      <fieldset>
        <legend>{q.prompt}</legend>
        {q.choices.map((c) => (
          <label key={c} className="check">
            <input
              name={q.id}
              type="checkbox"
              value={c}
              defaultChecked={values.includes(c)}
            />
            {c}
          </label>
        ))}
      </fieldset>
    );
  return (
    <label>
      {q.prompt}
      {q.kind === "YES_NO" || q.kind === "SINGLE_CHOICE" ? (
        <select {...props}>
          <option value="">No answer</option>
          {(q.kind === "YES_NO" ? ["Yes", "No"] : q.choices).map((c) => (
            <option key={c} value={c}>
              {c}
            </option>
          ))}
        </select>
      ) : q.kind === "LONG_TEXT" ? (
        <textarea {...props} maxLength={2000} />
      ) : (
        <input
          {...props}
          type={
            q.kind === "NUMBER" ? "number" : q.kind === "DATE" ? "date" : "text"
          }
          step={q.kind === "NUMBER" ? "any" : undefined}
          maxLength={250}
        />
      )}
    </label>
  );
}
