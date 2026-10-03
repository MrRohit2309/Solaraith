/**
 * workflowService.ts
 *
 * Typed API calls for the Workflow endpoints.
 * Workflows are nested under projects:
 *   POST   /api/projects/{projectId}/workflows
 *   GET    /api/projects/{projectId}/workflows
 *   GET    /api/projects/{projectId}/workflows/{workflowId}
 *   PUT    /api/projects/{projectId}/workflows/{workflowId}/status?status=<WorkflowStatus>
 *
 * All requests are authenticated via the Bearer token injected by authService's
 * axios interceptor.
 */

import type { Workflow, WorkflowStatus } from "../types/workflow";
import { api } from "./authService";

// ---------------------------------------------------------------------------
// Workflow API calls
// ---------------------------------------------------------------------------

/**
 * POST /api/projects/{projectId}/workflows
 * No body required — the backend creates the workflow for the given project.
 * Returns: WorkflowResponse
 */
async function createWorkflow(projectId: string): Promise<Workflow> {
  const response = await api.post<Workflow>(
    `/projects/${projectId}/workflows`
  );
  return response.data;
}

/**
 * GET /api/projects/{projectId}/workflows
 * Returns: WorkflowResponse[]
 */
async function getWorkflows(projectId: string): Promise<Workflow[]> {
  const response = await api.get<Workflow[]>(
    `/projects/${projectId}/workflows`
  );
  return response.data;
}

/**
 * GET /api/projects/{projectId}/workflows/{workflowId}
 * Returns: WorkflowResponse
 */
async function getWorkflow(
  projectId: string,
  workflowId: string
): Promise<Workflow> {
  const response = await api.get<Workflow>(
    `/projects/${projectId}/workflows/${workflowId}`
  );
  return response.data;
}

/**
 * PUT /api/projects/{projectId}/workflows/{workflowId}/status?status=<WorkflowStatus>
 * Returns: WorkflowResponse
 */
async function updateWorkflowStatus(
  projectId: string,
  workflowId: string,
  status: WorkflowStatus
): Promise<Workflow> {
  const response = await api.put<Workflow>(
    `/projects/${projectId}/workflows/${workflowId}/status`,
    null,
    { params: { status } }
  );
  return response.data;
}

// ---------------------------------------------------------------------------
// Export
// ---------------------------------------------------------------------------
export const workflowService = {
  createWorkflow,
  getWorkflows,
  getWorkflow,
  updateWorkflowStatus,
};
