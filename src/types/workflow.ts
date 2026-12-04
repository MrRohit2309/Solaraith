export type WorkflowStatus =
  | "PENDING"
  | "RUNNING"
  | "COMPLETED"
  | "FAILED"
  | "CANCELLED";

export type TaskStage =
  | "REQUIREMENT"
  | "ARCHITECTURE"
  | "FRONTEND"
  | "BACKEND"
  | "DATABASE"
  | "TESTING"
  | "CODE_REVIEW"
  | "DEVOPS";

export type TaskStatus =
  | "WAITING"
  | "RUNNING"
  | "COMPLETED"
  | "FAILED";

export type WorkflowMode = "FULL_STACK" | "FRONTEND_FIRST";

export interface WorkflowRun {
  mode?: WorkflowMode;
  id: string;
  projectId: string;
  status: WorkflowStatus;
  createdAt: string;
  updatedAt: string;
}

export interface WorkflowTask {
  id: string;
  workflowId: string;
  stage: TaskStage;
  status: TaskStatus;
  failureReason?: string | null;
  createdAt: string;
  updatedAt: string;
}