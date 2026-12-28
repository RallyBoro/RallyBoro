import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { Temporal } from "@js-temporal/polyfill";
import { client, message } from "../api";
import * as G from "../generated";
import { Alert, dateLabel, useLoad } from "../ui";
import { PlanningDialog } from "./PlanningDialog";

type Template = G.EventTemplatesQuery["eventTemplates"][number];
type Source = { event: G.EventFieldsFragment; count: number };

export function Templates({
  organizationId,
  source,
}: {
  organizationId: string;
  source?: Source;
}) {
  const [open, setOpen] = useState(false);
  const title = source ? "Save as template" : "Event templates";
  return (
    <>
      <button type="button" onClick={() => setOpen(true)}>
        {title}
      </button>
      {open && (
        <TemplateDialog
          key={organizationId}
          title={title}
          organizationId={organizationId}
          source={source}
          dismiss={() => setOpen(false)}
        />
      )}
    </>
  );
}

function TemplateDialog({
  organizationId,
  source,
  title,
  dismiss,
}: {
  organizationId: string;
  source?: Source;
  title: string;
  dismiss: () => void;
}) {
  const load = useLoad(
    async () =>
      (await client.request(G.EventTemplatesDocument, { organizationId }))
        .eventTemplates,
    [organizationId],
  );
  const navigate = useNavigate();
  const [id, select] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [editing, setEditing] = useState(false);
  const current = load.data?.find((t) => t.id === id);
  async function run(action: () => Promise<void>) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await action();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  function reset(text: string) {
    select("");
    setEditing(false);
    setNotice(text);
    load.refresh();
  }
  return (
    <PlanningDialog
      title={title}
      close={() => {
        if (!busy) dismiss();
      }}
    >
      {notice && (
        <p role="status" className="success">
          {notice}
        </p>
      )}
      {notice && source ? (
        <button type="button" className="primary" onClick={dismiss}>
          Done
        </button>
      ) : load.loading ? (
        <p role="status">Loading templates…</p>
      ) : load.error ? (
        <Alert>{load.error}</Alert>
      ) : !source && !load.data?.length ? (
        <p>
          Open an upcoming or past event and choose{" "}
          <strong>Save as template</strong> to reuse its schedule.
        </p>
      ) : (
        <fieldset className="question-stack" disabled={busy}>
          <label>
            {source ? "Save to" : "Template"}
            <select
              value={id}
              onChange={(e) => {
                select(e.target.value);
                setEditing(false);
                setError("");
                setNotice("");
              }}
            >
              <option value="">
                {source ? "New template" : "Select a template"}
              </option>
              {load.data?.map((t) => (
                <option key={t.id} value={t.id}>
                  {t.name} ({t.dates.length}{" "}
                  {t.dates.length === 1 ? "date" : "dates"})
                </option>
              ))}
            </select>
          </label>
          {source || editing ? (
            <form
              key={id}
              className="question-stack"
              onSubmit={(e) => {
                e.preventDefault();
                const f = new FormData(e.currentTarget);
                if (
                  current &&
                  source &&
                  !confirm(
                    "Replace this template with the selected schedule? Existing events will stay unchanged.",
                  )
                )
                  return;
                void run(async () => {
                  await client.request(G.SaveTemplateDocument, {
                    input: {
                      organizationId,
                      id: current?.id,
                      revision: current?.revision,
                      name: String(f.get("name")),
                      description: String(f.get("description")),
                      sourceId: source?.event.id,
                      entireSeries: f.get("scope") === "series",
                    },
                  });
                  reset(source ? "Template saved." : "Template updated.");
                });
              }}
            >
              {source && source.count > 1 && (
                <label>
                  Include
                  <select name="scope">
                    <option value="event">This event only</option>
                    <option value="series">
                      Entire series ({source.count} dates)
                    </option>
                  </select>
                </label>
              )}
              <label>
                Template name
                <input
                  name="name"
                  defaultValue={current?.name ?? source?.event.title}
                  required
                  maxLength={120}
                />
              </label>
              <label>
                Description (optional)
                <textarea
                  name="description"
                  defaultValue={current?.description}
                  maxLength={1000}
                />
              </label>
              {source && (
                <p className="small">
                  Includes event details, jobs, shifts, questions and supply
                  requests. People, answers and access settings stay with the
                  original events.
                </p>
              )}
              <div className="action-row">
                <button className="primary">
                  {source
                    ? current
                      ? "Replace template"
                      : "Save template"
                    : "Save changes"}
                </button>
                {editing && (
                  <button type="button" onClick={() => setEditing(false)}>
                    Cancel
                  </button>
                )}
              </div>
            </form>
          ) : (
            current && (
              <>
                {current.description && <p>{current.description}</p>}
                <div className="action-row">
                  <button onClick={() => setEditing(true)}>
                    Rename or edit description
                  </button>
                  <button
                    onClick={() => {
                      if (
                        confirm(
                          "Delete this template? Existing events will stay unchanged.",
                        )
                      )
                        void run(async () => {
                          await client.request(G.DeleteTemplateDocument, {
                            organizationId,
                            id,
                            revision: current.revision,
                          });
                          reset("Template deleted.");
                        });
                    }}
                  >
                    Delete template
                  </button>
                </div>
                <Preview
                  key={id}
                  template={current}
                  create={(startDate, offsets) =>
                    void run(async () => {
                      const result = await client.request(
                        G.ApplyTemplateDocument,
                        {
                          id,
                          organizationId,
                          revision: current.revision,
                          startDate,
                          offsets,
                        },
                      );
                      navigate("/events/" + result.applyTemplate[0] + "/edit");
                    })
                  }
                />
              </>
            )
          )}
        </fieldset>
      )}
      {error && <Alert>{error}</Alert>}
    </PlanningDialog>
  );
}

function Preview({
  template,
  create,
}: {
  template: Template;
  create: (start: string, offsets: number[]) => void;
}) {
  const [start, setStart] = useState("");
  const [selected, setSelected] = useState(template.dates.map((d) => d.offset));
  const first =
    start && /^\d{4}-\d\d-\d\d$/.test(start)
      ? Temporal.PlainDate.from(start)
      : null;
  return (
    <form
      className="question-stack"
      onSubmit={(e) => {
        e.preventDefault();
        if (first && selected.length) create(start, selected);
      }}
    >
      <label>
        First date
        <input
          type="date"
          required
          max="9998-12-31"
          value={start}
          onChange={(e) => setStart(e.target.value)}
        />
      </label>
      {first && (
        <>
          <p>
            Review the schedule. Unchecking a date leaves the others in place.
            All events start as hidden drafts.
          </p>
          {template.dates.map((d) => (
            <label key={d.offset} className="check">
              <input
                type="checkbox"
                checked={selected.includes(d.offset)}
                onChange={(e) =>
                  setSelected(
                    e.target.checked
                      ? [...selected, d.offset]
                      : selected.filter((n) => n !== d.offset),
                  )
                }
              />
              <span>
                {dateLabel(first.add({ days: d.offset }).toString())} ·{" "}
                {d.title}
                <br />
                <small>
                  {d.timezone} · Jobs {d.jobs} · Shifts {d.shifts} · Supply
                  requests {d.supplies}
                </small>
              </span>
            </label>
          ))}
          <button className="primary" disabled={!selected.length}>
            Create {selected.length}{" "}
            {selected.length === 1 ? "draft" : "drafts"}
          </button>
        </>
      )}
    </form>
  );
}
