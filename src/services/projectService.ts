/**
 * projectService.ts
 *
 * Typed API calls for the Project CRUD endpoints.
 * All requests are authenticated via the Bearer token injected by authService's
 * axios interceptor.
 *
 * Backend base: POST/GET /api/projects, GET/PUT/DELETE /api/projects/{id}
 */

import type {
  Project,
  ProjectCreateRequest,
  ProjectUpdateRequest,
} from "../types/project";
import { api } from "./authService";

// ---------------------------------------------------------------------------
// Project API calls
// ---------------------------------------------------------------------------

/**
 * POST /api/projects
 * Body: { name, description? }
 * Returns: ProjectResponse
 */
async function createProject(data: ProjectCreateRequest): Promise<Project> {
  const response = await api.post<Project>("/projects", data);
  return response.data;
}

/**
 * GET /api/projects
 * Returns: ProjectResponse[]  (only projects owned by the current user)
 */
async function getProjects(): Promise<Project[]> {
  const response = await api.get<Project[]>("/projects");
  return response.data;
}

/**
 * GET /api/projects/{id}
 * Returns: ProjectResponse
 */
async function getProject(id: string): Promise<Project> {
  const response = await api.get<Project>(`/projects/${id}`);
  return response.data;
}

/**
 * PUT /api/projects/{id}
 * Body: { name, description?, status? }
 * Returns: ProjectResponse
 */
async function updateProject(
  id: string,
  data: ProjectUpdateRequest
): Promise<Project> {
  const response = await api.put<Project>(`/projects/${id}`, data);
  return response.data;
}

/**
 * DELETE /api/projects/{id}
 * Returns: 204 No Content
 */
async function deleteProject(id: string): Promise<void> {
  await api.delete(`/projects/${id}`);
}

// ---------------------------------------------------------------------------
// Export
// ---------------------------------------------------------------------------
export const projectService = {
  createProject,
  getProjects,
  getProject,
  updateProject,
  deleteProject,
};
