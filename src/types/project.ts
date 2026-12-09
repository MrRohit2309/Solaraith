export type ProjectStatus =
  | "DRAFT"
  | "PLANNING"
  | "BUILDING"
  | "TESTING"
  | "COMPLETED"
  | "FAILED";

export interface Project {
  studio?: boolean;
  id: string;
  name: string;
  description: string | null;
  status: ProjectStatus;
  userId: string;
  createdAt: string;
  updatedAt: string;
}

export interface CreateProjectRequest {
  studio?: boolean;
  name: string;
  description?: string;
}

export interface UpdateProjectRequest {
  name: string;
  description?: string;
  status?: ProjectStatus;
}
