import { create } from "zustand";

export interface Agent {
  id: string;
  name: string;
  description: string;
  status: string;
  progress: number;
  currentTask: string;
  lastAction: string;
  filesAffected: string[];
  recentActivity: string[];
}

export interface ActivityLog {
  text: string;
  time: string;
  agentId?: string;
  timestamp: Date;
}

export interface Project {
  id: string;
  name: string;
  description: string;
  status: "Building" | "Completed" | "Testing";
  progress: number;
  currentAgent: string;
  lastActivity: string;
  updated: string;
}

export interface DashboardState {
  stats: {
    totalProjects: number;
    activeAgentsCount: number;
    completedTasks: number;
    buildTime: string;
    successRate: string;
  };
  projects: Project[];
  agents: Agent[];
  activities: ActivityLog[];
  selectedAgent: Agent | null;
  consoleCommands: string[];
  consoleLogs: string[];
  isExecutingCommand: boolean;
  commandProgress: number;
  
  // Actions
  tick: () => void;
  selectAgent: (agent: Agent | null) => void;
  executeCommand: (command: string, targetAgentId?: string) => void;
  clearConsole: () => void;
  startSimulation: () => () => void; // Returns unsubscribe cleanup function
}

// Fixed initial agents config
const INITIAL_AGENTS: Agent[] = [
  {
    id: "architecture",
    name: "Architecture Agent",
    description: "System architecture design & blueprinting",
    status: "Planning",
    progress: 40,
    currentTask: "Analyzing system requirements and designing modular structure",
    lastAction: "Configured API boundaries and architectural layers",
    filesAffected: ["architecture-blueprint.md", "system-design.json"],
    recentActivity: ["Parsed requirements draft", "Configured directory structure layout", "Drafted module dependency maps"]
  },
  {
    id: "database",
    name: "Database Agent",
    description: "SQL/NoSQL schema migrations and optimization",
    status: "Waiting",
    progress: 0,
    currentTask: "Waiting for architecture blueprint to complete",
    lastAction: "Idle",
    filesAffected: [],
    recentActivity: []
  },
  {
    id: "backend",
    name: "Backend Agent",
    description: "Server-side routing, controllers, and business logic",
    status: "Waiting",
    progress: 0,
    currentTask: "Waiting for database schema generation",
    lastAction: "Idle",
    filesAffected: [],
    recentActivity: []
  },
  {
    id: "testing",
    name: "Testing Agent",
    description: "Unit, integration, and E2E test suite generation",
    status: "Waiting",
    progress: 0,
    currentTask: "Waiting for backend assembly to generate tests",
    lastAction: "Idle",
    filesAffected: [],
    recentActivity: []
  },
  {
    id: "security",
    name: "Security Agent",
    description: "Vulnerability auditing, dependency tree scanning, and secrets detection",
    status: "Waiting",
    progress: 0,
    currentTask: "Waiting for backend routes and auth modules",
    lastAction: "Idle",
    filesAffected: [],
    recentActivity: []
  },
  {
    id: "deployment",
    name: "Deployment Agent",
    description: "Docker packaging, container configurations, and CI/CD pipelines",
    status: "Waiting",
    progress: 0,
    currentTask: "Waiting for pipeline validation approval",
    lastAction: "Idle",
    filesAffected: [],
    recentActivity: []
  }
];

// Initial projects
const INITIAL_PROJECTS: Project[] = [
  {
    id: "ai-learning",
    name: "AI Learning Platform",
    description: "AI-powered personalized learning application",
    status: "Building",
    progress: 12,
    currentAgent: "Architecture",
    lastActivity: "Architecture Agent analyzing system requirements and defining structure",
    updated: "Just now"
  },
  {
    id: "task-saas",
    name: "Task Management SaaS",
    description: "Collaborative task management platform",
    status: "Completed",
    progress: 100,
    currentAgent: "None",
    lastActivity: "Deployment Agent successfully launched release to live environment",
    updated: "18 min ago"
  },
  {
    id: "ecommerce",
    name: "E-Commerce Platform",
    description: "Full-stack online shopping application",
    status: "Completed",
    progress: 100,
    currentAgent: "None",
    lastActivity: "Deployment Agent deployed to staging cluster",
    updated: "34 min ago"
  }
];

// Initial activities
const INITIAL_ACTIVITIES: ActivityLog[] = [
  {
    text: "Architecture Agent analyzed project requirements",
    time: "Just now",
    agentId: "architecture",
    timestamp: new Date()
  },
  {
    text: "Deployment Agent successfully launched task-saas release to production",
    time: "18 min ago",
    agentId: "deployment",
    timestamp: new Date(Date.now() - 18 * 60 * 1000)
  },
  {
    text: "Testing Agent compiled coverage report for task-saas (96.4% test pass)",
    time: "24 min ago",
    agentId: "testing",
    timestamp: new Date(Date.now() - 24 * 60 * 1000)
  },
  {
    text: "Database Agent optimized indexes for e-commerce catalog searches",
    time: "34 min ago",
    agentId: "database",
    timestamp: new Date(Date.now() - 34 * 60 * 1000)
  }
];

let simStep = 0; // Simulated pipeline index

export const useDashboardStore = create<DashboardState>((set, get) => ({
  stats: {
    totalProjects: 12,
    activeAgentsCount: 1,
    completedTasks: 8,
    buildTime: "14m",
    successRate: "98.5%"
  },
  projects: INITIAL_PROJECTS,
  agents: INITIAL_AGENTS,
  activities: INITIAL_ACTIVITIES,
  selectedAgent: null,
  consoleCommands: [],
  consoleLogs: [
    "Solaraith Core OS v1.2.0 initialized.",
    "Connecting agent grid routing... [OK]",
    "Workspace ready. Type a command or run suggested operations."
  ],
  isExecutingCommand: false,
  commandProgress: 0,

  selectAgent: (agent) => set({ selectedAgent: agent }),

  clearConsole: () => set({ consoleLogs: [] }),

  executeCommand: (command, targetAgentId) => {
    const { isExecutingCommand, consoleCommands, consoleLogs } = get();
    if (isExecutingCommand) return;

    const newCommands = [...consoleCommands, command];
    const userLog = `solaraith-workspace $ ${command}`;
    
    set({
      isExecutingCommand: true,
      commandProgress: 0,
      consoleCommands: newCommands,
      consoleLogs: [...consoleLogs, userLog, `Initializing executor module for: "${command}"...`]
    });

    let currentProgress = 0;
    const targetAgentName = targetAgentId 
      ? INITIAL_AGENTS.find(a => a.id === targetAgentId)?.name || "System"
      : "Core Coordinator";

    const logsByStep = [
      `[${targetAgentName}] Resolving dependencies...`,
      `[${targetAgentName}] Executing task: "${command}"`,
      `[${targetAgentName}] Validating syntax and configuration structures...`,
      `[${targetAgentName}] Completed. Code compiled successfully.`
    ];

    const interval = setInterval(() => {
      currentProgress += 10;
      const logIndex = Math.floor(currentProgress / 30);
      
      const newLogs = [...get().consoleLogs];
      if (logIndex < logsByStep.length && !newLogs.includes(logsByStep[logIndex])) {
        newLogs.push(logsByStep[logIndex]);
      }

      if (currentProgress >= 100) {
        clearInterval(interval);
        newLogs.push(`Command finished with exit code 0 (success).`);
        
        // Add to activities
        const newActivity: ActivityLog = {
          text: `User executed '${command}' on ${targetAgentName}`,
          time: "Just now",
          agentId: targetAgentId,
          timestamp: new Date()
        };

        set({
          isExecutingCommand: false,
          commandProgress: 100,
          consoleLogs: newLogs,
          activities: [newActivity, ...get().activities],
          stats: {
            ...get().stats,
            completedTasks: get().stats.completedTasks + 1
          }
        });
      } else {
        set({
          commandProgress: currentProgress,
          consoleLogs: newLogs
        });
      }
    }, 400);
  },

  tick: () => {
    // Advanced simulation steps (0 to 13)
    simStep = (simStep + 1) % 14;
    const currentAgents = [...get().agents];
    const currentProjects = [...get().projects];
    const currentActivities = [...get().activities];
    const stats = { ...get().stats };

    let activeAgentId = "architecture";
    let progress = 0;
    let activityText = "";
    let activeAgentCount = 1;
    let affectedFiles: string[] = [];
    let recentActions: string[] = [];

    // Helper to reset agents to waiting
    const resetToWaiting = (id: string, currentTask: string) => {
      const idx = currentAgents.findIndex(a => a.id === id);
      if (idx !== -1) {
        currentAgents[idx] = {
          ...currentAgents[idx],
          status: "Waiting",
          progress: 0,
          currentTask,
          lastAction: "Idle",
          filesAffected: [],
          recentActivity: []
        };
      }
    };

    switch (simStep) {
      case 0: // Architecture planning
        activeAgentId = "architecture";
        progress = 12;
        activityText = "Architecture Agent analyzing system requirements and defining structure";
        affectedFiles = ["architecture-blueprint.md", "system-design.json"];
        recentActions = ["Parsed requirements draft", "Configured directory structure layout"];
        
        // Update Architecture
        currentAgents[0] = {
          ...currentAgents[0],
          status: "Planning",
          progress: 40,
          currentTask: "Analyzing system requirements and designing modular structure",
          lastAction: "Configured API boundaries and architectural layers",
          filesAffected: affectedFiles,
          recentActivity: recentActions
        };
        // Reset others to waiting
        resetToWaiting("database", "Waiting for architecture blueprint to complete");
        resetToWaiting("backend", "Waiting for database schema generation");
        resetToWaiting("testing", "Waiting for backend assembly to generate tests");
        resetToWaiting("security", "Waiting for backend routes and auth modules");
        resetToWaiting("deployment", "Waiting for pipeline validation approval");
        break;

      case 1: // Architecture completed, database starts designing
        activeAgentId = "database";
        progress = 24;
        activityText = "Architecture Agent generated system blueprints and class diagrams";
        affectedFiles = ["architecture-blueprint.md", "system-design.json"];
        
        // Complete Architecture
        currentAgents[0] = {
          ...currentAgents[0],
          status: "Completed",
          progress: 100,
          currentTask: "Idle - Architecture blueprint published",
          lastAction: "Completed system design specifications",
          filesAffected: affectedFiles
        };

        // Start Database designing
        currentAgents[1] = {
          ...currentAgents[1],
          status: "Designing",
          progress: 25,
          currentTask: "Designing relational database schema structures",
          lastAction: "Mapping entity relationship diagrams",
          filesAffected: ["prisma/schema.prisma"],
          recentActivity: ["Created db model specifications", "Verified postgres settings"]
        };
        activeAgentCount = 1;
        break;

      case 2: // Database designing mid-way
        activeAgentId = "database";
        progress = 35;
        activityText = "Database Agent designing PostgreSQL schema structures and indexes";
        affectedFiles = ["prisma/schema.prisma"];
        
        currentAgents[1] = {
          ...currentAgents[1],
          status: "Designing",
          progress: 65,
          currentTask: "Creating PostgreSQL migration steps and table indices",
          lastAction: "Adding indexes on user search keys",
          filesAffected: affectedFiles,
          recentActivity: ["Indexed key-value pairs", "Designed foreign key relations"]
        };
        break;

      case 3: // Database completed, Backend starts generating
        activeAgentId = "backend";
        progress = 48;
        activityText = "Database Agent generated migration scripts and optimized SQL keys";
        affectedFiles = ["migrations/init.sql"];

        // Complete Database
        currentAgents[1] = {
          ...currentAgents[1],
          status: "Completed",
          progress: 100,
          currentTask: "Idle - Database schema finalized",
          lastAction: "Completed sql index updates and init script",
          filesAffected: affectedFiles
        };

        // Start Backend
        currentAgents[2] = {
          ...currentAgents[2],
          status: "Generating",
          progress: 15,
          currentTask: "Generating express REST API middleware and routers",
          lastAction: "Scaffolding backend source structure",
          filesAffected: ["src/routes/users.ts"],
          recentActivity: ["Generated server.ts config", "Configured express JSON parsers"]
        };
        break;

      case 4: // Backend generating controllers
        activeAgentId = "backend";
        progress = 60;
        activityText = "Backend Agent generating JWT authentication middleware and user endpoints";
        affectedFiles = ["src/routes/users.ts", "src/auth/middleware.ts"];

        currentAgents[2] = {
          ...currentAgents[2],
          status: "Generating",
          progress: 55,
          currentTask: "Building route controllers and user verification models",
          lastAction: "Generated JWT middleware handler",
          filesAffected: affectedFiles,
          recentActivity: ["Added bcrypt password hashing", "Configured authorization middlewares"]
        };
        break;

      case 5: // Backend compiling and testing
        activeAgentId = "backend";
        progress = 70;
        activityText = "Backend Agent generating route controllers and compiling source code";
        affectedFiles = ["src/controllers/userController.ts", "src/app.ts"];

        currentAgents[2] = {
          ...currentAgents[2],
          status: "Testing",
          progress: 80,
          currentTask: "Assembling backend modules and verifying compiler checks",
          lastAction: "Compiling TS modules with target ESNext",
          filesAffected: affectedFiles,
          recentActivity: ["Assembled routes module", "Resolved missing export types"]
        };
        break;

      case 6: // Backend complete, Testing starts running
        activeAgentId = "testing";
        progress = 76;
        activityText = "Backend Agent integrated routing and successfully assembled compiler check";
        affectedFiles = ["src/index.ts"];

        // Complete Backend
        currentAgents[2] = {
          ...currentAgents[2],
          status: "Completed",
          progress: 100,
          currentTask: "Idle - Backend modules assembled and checked",
          lastAction: "Published compiled server build outputs",
          filesAffected: affectedFiles
        };

        // Start Testing
        currentAgents[3] = {
          ...currentAgents[3],
          status: "Running",
          progress: 30,
          currentTask: "Generating Jest assertions and E2E simulation suites",
          lastAction: "Setting up test environment harness",
          filesAffected: ["tests/user.test.ts"],
          recentActivity: ["Created auth integration test", "Generated test server fixtures"]
        };
        break;

      case 7: // Testing running mid-way
        activeAgentId = "testing";
        progress = 82;
        activityText = "Testing Agent executing unit and integration test suites";
        affectedFiles = ["tests/user.test.ts", "tests/auth.test.ts"];

        currentAgents[3] = {
          ...currentAgents[3],
          status: "Running",
          progress: 70,
          currentTask: "Executing integration test cases in virtual container",
          lastAction: "Running tests in authentication category",
          filesAffected: affectedFiles,
          recentActivity: ["Executed route test suite", "Checked mock token assertions"]
        };
        break;

      case 8: // Testing completes/passed, Security starts scanning
        activeAgentId = "security";
        progress = 88;
        activityText = "Testing Agent completed test runs with 100% pass rate";
        affectedFiles = ["coverage/lcov-report/index.html"];

        // Complete Testing
        currentAgents[3] = {
          ...currentAgents[3],
          status: "Passed",
          progress: 100,
          currentTask: "Idle - Testing suites executed cleanly",
          lastAction: "Generated lcov reports",
          filesAffected: affectedFiles
        };

        // Start Security
        currentAgents[4] = {
          ...currentAgents[4],
          status: "Scanning",
          progress: 20,
          currentTask: "Auditing dependency trees and searching for credential leakage",
          lastAction: "Running npm audit vulnerability scan",
          filesAffected: ["package-lock.json"],
          recentActivity: ["Configured security check rules", "Audited npm dependency nodes"]
        };
        break;

      case 9: // Security scanning mid-way
        activeAgentId = "security";
        progress = 92;
        activityText = "Security Agent auditing dependency trees and scanning for open ports";
        affectedFiles = ["package-lock.json", "src/auth/middleware.ts"];

        currentAgents[4] = {
          ...currentAgents[4],
          status: "Scanning",
          progress: 75,
          currentTask: "Scanning route endpoints for SQL injection vulnerabilities",
          lastAction: "Auditing sanitization helpers on user inputs",
          filesAffected: affectedFiles,
          recentActivity: ["Scanned router controllers", "Audited database model sanitization"]
        };
        break;

      case 10: // Security completes/passed, Deployment ready
        activeAgentId = "deployment";
        progress = 96;
        activityText = "Security Agent completed audits. Clean score: 0 risks detected";
        affectedFiles = ["security-scan.json"];

        // Complete Security
        currentAgents[4] = {
          ...currentAgents[4],
          status: "Passed",
          progress: 100,
          currentTask: "Idle - Audit completed, all files secured",
          lastAction: "Published vulnerability scan report summary",
          filesAffected: affectedFiles
        };

        // Start Deployment
        currentAgents[5] = {
          ...currentAgents[5],
          status: "Ready",
          progress: 20,
          currentTask: "Configuring docker containers and static asset compilation",
          lastAction: "Loading target config parameters",
          filesAffected: ["Dockerfile"],
          recentActivity: ["Sourced base node alpine image", "Verified nginx config values"]
        };
        break;

      case 11: // Deployment deploying
        activeAgentId = "deployment";
        progress = 98;
        activityText = "Deployment Agent building Docker container assets and compiling static files";
        affectedFiles = ["Dockerfile", "dist/assets/index.js"];

        currentAgents[5] = {
          ...currentAgents[5],
          status: "Deploying",
          progress: 60,
          currentTask: "Uploading container images to AWS ECR and configuring Kubernetes pods",
          lastAction: "Pushing image to container repository",
          filesAffected: affectedFiles,
          recentActivity: ["Tagged docker image", "Prepared kubernetes YAML layouts"]
        };
        break;

      case 12: // Deployment complete/deployed
        activeAgentId = "none";
        progress = 100;
        activityText = "Deployment Agent successfully launched release to live environment";
        affectedFiles = ["kubernetes/deployment.yaml", "helm/values.yaml"];

        // Complete Deployment
        currentAgents[5] = {
          ...currentAgents[5],
          status: "Deployed",
          progress: 100,
          currentTask: "Idle - Release active on production cluster",
          lastAction: "Applied kubernetes deploy resources",
          filesAffected: affectedFiles
        };
        
        // Increase stats
        stats.totalProjects = 13;
        stats.completedTasks = stats.completedTasks + 6; // 6 agent tasks completed!
        activeAgentCount = 0;
        break;

      case 13: // Waiting/Idle before reset
        activeAgentId = "none";
        progress = 100;
        activityText = "AI Learning Platform build pipeline finished. All systems optimized.";
        activeAgentCount = 0;
        affectedFiles = [];
        break;
    }

    // Update Project Status
    currentProjects[0] = {
      ...currentProjects[0],
      progress,
      status: progress === 100 ? "Completed" : progress >= 76 ? "Testing" : "Building",
      currentAgent: activeAgentId === "none" ? "None" : INITIAL_AGENTS.find(a => a.id === activeAgentId)?.name || "None",
      lastActivity: activityText,
      updated: "Just now"
    };

    // Update active agents count
    stats.activeAgentsCount = activeAgentCount;

    // Fluctuate stats slightly for live feeling
    stats.buildTime = simStep % 2 === 0 ? "13m" : "14m";
    stats.successRate = simStep % 4 === 0 ? "98.6%" : simStep % 4 === 2 ? "98.4%" : "98.5%";

    // Append to activities
    const newLog: ActivityLog = {
      text: activityText,
      time: "Just now",
      agentId: activeAgentId !== "none" ? activeAgentId : undefined,
      timestamp: new Date()
    };

    // Keep activity feed to max 20 entries
    const newActivitiesList = [newLog, ...currentActivities].slice(0, 20);

    // Update relative timestamps for older activities
    const updatedActivities = newActivitiesList.map((act) => {
      const diffMs = Date.now() - act.timestamp.getTime();
      const diffMins = Math.floor(diffMs / 60000);
      let timeStr = "Just now";
      if (diffMins > 0) {
        timeStr = `${diffMins} min ago`;
      }
      return {
        ...act,
        time: timeStr
      };
    });

    // Update selected agent details if one is selected
    const selectedAgent = get().selectedAgent;
    let updatedSelectedAgent = selectedAgent;
    if (selectedAgent) {
      const freshAgent = currentAgents.find(a => a.id === selectedAgent.id);
      if (freshAgent) {
        updatedSelectedAgent = freshAgent;
      }
    }

    set({
      agents: currentAgents,
      projects: currentProjects,
      activities: updatedActivities,
      stats,
      selectedAgent: updatedSelectedAgent
    });
  },

  startSimulation: () => {
    const interval = setInterval(() => {
      get().tick();
    }, 6000);

    return () => clearInterval(interval);
  }
}));
