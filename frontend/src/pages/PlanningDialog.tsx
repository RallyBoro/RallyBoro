import { useLayoutEffect, useRef, type ReactNode } from "react";

export function PlanningDialog({ title, close, children }: { title: string; close: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null);
  useLayoutEffect(() => {
    const dialog = ref.current!;
    dialog.showModal();
    // Close while the dialog is still connected so the browser restores focus to its opener.
    return () => dialog.close();
  }, []);
  return (
    <dialog
      ref={ref}
      className="planning-dialog"
      aria-label={title}
      onCancel={(e) => {
        e.preventDefault();
        close();
      }}
    >
      <div className="action-row">
        <h2>{title}</h2>
        <button type="button" onClick={close}>
          Close
        </button>
      </div>
      {children}
    </dialog>
  );
}
