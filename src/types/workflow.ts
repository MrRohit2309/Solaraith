// Typed interfaces matching backend WorkflowResponse and WorkflowStatus enum.

export type WorkflowStatus =
  | "PENDING"
  | "RUNNING"
  | "COMPLETED"
  | "FAILED"
  | "CANCELLED";

export interface Workflow {
  id: string;
  projectId: string;
  status: WorkflowStatus;
  createdAt: string;
  updatedAt: string;
}
