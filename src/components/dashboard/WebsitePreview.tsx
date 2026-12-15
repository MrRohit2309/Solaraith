import { useEffect, useRef, useState } from "react";
import {readBuild} from "../../services/studio";
import { getWorkflowWebsitePreview, type WebsitePreviewBundle } from "../../services/workflowService";

import { makeWebsitePreviewDocument, STORAGE_LIMIT, STORAGE_MESSAGE } from "./websitePreviewDocument";

export default function WebsitePreview({ projectId, workflowId, studio=false, candidatePath, storageScope }: { projectId: string; workflowId: string; studio?:boolean; candidatePath?:string; storageScope?:string }) {
  const iframe = useRef<HTMLIFrameElement>(null);
  const [document, setDocument] = useState("");
  const [error, setError] = useState("");

  useEffect(() => {
    const storageKey = studio ? (candidatePath?"solaraith.candidate.v1:":"solaraith.studio.v1:")+projectId : `solaraith.website-preview.v1:${projectId}:${workflowId}`;
    const scopedKey = storageScope ? storageKey+":"+storageScope : storageKey;
    const controller = new AbortController();
    function savePreviewStorage(event: MessageEvent) {
      if (event.origin !== "null" || event.source !== iframe.current?.contentWindow) return;
      const message = event.data;
      if (message?.type !== STORAGE_MESSAGE || typeof message.snapshot !== "string" ||
          message.snapshot.length > STORAGE_LIMIT) return;
      try {
        const entries: unknown = JSON.parse(message.snapshot);
        if (Array.isArray(entries) && entries.every(entry => Array.isArray(entry) && entry.length === 2 &&
            typeof entry[0] === "string" && typeof entry[1] === "string")) {
          window.localStorage.setItem(scopedKey, message.snapshot);
        }
      } catch {
        // Ignore invalid snapshots and browser storage failures.
      }
    }
    window.addEventListener("message", savePreviewStorage);
    void (studio ? readBuild<WebsitePreviewBundle>(projectId,candidatePath??"/"+workflowId+"/preview",controller.signal) : getWorkflowWebsitePreview(projectId, workflowId, controller.signal))
      .then(bundle => {
        if (controller.signal.aborted) return;
        let saved = "[]";
        try {
          const value = window.localStorage.getItem(scopedKey);
          if (value && value.length <= STORAGE_LIMIT) saved = value;
        } catch {
          // Keep the preview usable when browser storage is disabled.
        }
        setDocument(makeWebsitePreviewDocument(bundle, saved, window.location.origin));
      })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) {
          setError(failure instanceof Error ? failure.message : "Unable to open website preview.");
        }
      });
    return () => {
      controller.abort();
      window.removeEventListener("message", savePreviewStorage);
    };
  }, [projectId, workflowId, studio,candidatePath,storageScope]);

  if (error) return <p role="alert" className="mt-3 text-sm text-red-500">{error}</p>;
  if (!document) return <p role="status" className="mt-3 text-sm">Loading website preview…</p>;
  return (
    <>
      <p className="mt-3 text-sm text-[var(--muted-foreground)]">
        Demo data is stored in this browser. Backend and database implementation are deferred.
      </p>
      <iframe data-candidate-path={candidatePath} ref={iframe} title="Generated website preview" sandbox="allow-scripts"
        referrerPolicy="no-referrer" srcDoc={document}
        className="mt-3 h-[70vh] min-h-96 w-full rounded-lg border border-[var(--border)] bg-white" />
    </>
  );
}
