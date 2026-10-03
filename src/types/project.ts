// Typed interfaces matching backend ProjectResponse, ProjectCreateRequest,
// ProjectUpdateRequest, and ProjectStatus enum.

export type ProjectStatus =
  | "DRAFT"
  | "PLANNING"
  | "BUILDING"
  | "TESTING"
  | "COMPLETED"
  | "FAILED";

export interface Project {
  id: string;
  name: string;
  description: string | null;
  status: ProjectStatus;
  userId: string;
  createdAt: string;
  updatedAt: string;
}

export interface ProjectCreateRequest {
  name: string;
  description?: string;
}

export interface ProjectUpdateRequest {
  name: string;
  description?: string;
  status?: ProjectStatus;
}
