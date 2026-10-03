import { getToken } from "./authService";

import type {
  WorkflowRun,
  WorkflowStatus,
  WorkflowTask,
} from "../types/workflow";

const API_BASE_URL =
  import.meta.env.VITE_API_BASE_URL || "http://localhost:8080/api";

function getHeaders(): HeadersInit {
  const token = getToken();

  return {
    "Content-Type": "application/json",
    ...(token
      ? {
          Authorization: `Bearer ${token}`,
        }
      : {}),
  };
}

async function handleResponse<T>(
  response: Response,
): Promise<T> {
  if (!response.ok) {
    let message = `Request failed with status ${response.status}`;

    try {
      const error = await response.json();

      if (error?.message) {
        message = error.message;
      }
    } catch {
      // Keep default error message.
    }

    throw new Error(message);
  }

  return response.json() as Promise<T>;
}

/**
 * Create a workflow for a project.
 *
 * Backend:
 * POST /api/projects/{projectId}/workflows
 */
export async function createWorkflow(
  projectId: string,
): Promise<WorkflowRun> {
  const response = await fetch(
    `${API_BASE_URL}/projects/${projectId}/workflows`,
    {
      method: "POST",
      headers: getHeaders(),
    },
  );

  return handleResponse<WorkflowRun>(response);
}

/**
 * Get all workflows for a project.
 *
 * Backend:
 * GET /api/projects/{projectId}/workflows
 */
export async function getWorkflows(
  projectId: string,
): Promise<WorkflowRun[]> {
  const response = await fetch(
    `${API_BASE_URL}/projects/${projectId}/workflows`,
    {
      method: "GET",
      headers: getHeaders(),
    },
  );

  return handleResponse<WorkflowRun[]>(response);
}

/**
 * Get one workflow for a project.
 *
 * Backend:
 * GET /api/projects/{projectId}/workflows/{workflowId}
 */
export async function getWorkflow(
  projectId: string,
  workflowId: string,
): Promise<WorkflowRun> {
  const response = await fetch(
    `${API_BASE_URL}/projects/${projectId}/workflows/${workflowId}`,
    {
      method: "GET",
      headers: getHeaders(),
    },
  );

  return handleResponse<WorkflowRun>(response);
}

/**
 * Get all tasks belonging to a workflow.
 *
 * Backend:
 * GET /api/projects/{projectId}/workflows/{workflowId}/tasks
 */
export async function getWorkflowTasks(
  projectId: string,
  workflowId: string,
): Promise<WorkflowTask[]> {
  const response = await fetch(
    `${API_BASE_URL}/projects/${projectId}/workflows/${workflowId}/tasks`,
    {
      method: "GET",
      headers: getHeaders(),
    },
  );

  return handleResponse<WorkflowTask[]>(response);
}

/**
 * Update workflow status.
 *
 * Backend:
 * PUT /api/projects/{projectId}/workflows/{workflowId}/status?status=RUNNING
 */
export async function updateWorkflowStatus(
  projectId: string,
  workflowId: string,
  status: WorkflowStatus,
): Promise<WorkflowRun> {
  const response = await fetch(
    `${API_BASE_URL}/projects/${projectId}/workflows/${workflowId}/status?status=${encodeURIComponent(status)}`,
    {
      method: "PUT",
      headers: getHeaders(),
    },
  );

  return handleResponse<WorkflowRun>(response);
}