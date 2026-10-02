import { motion, AnimatePresence } from "framer-motion";
import { useEffect } from "react";
import { useDashboardStore } from "../../store/dashboardStore";
import {
  Activity,
  ArrowRight,
  CheckCircle2,
  Clock3,
  Code2,
  Database,
  GitBranch,
  Rocket,
  ShieldCheck,
  TestTube2,
} from "lucide-react";
import { Link } from "react-router-dom";

export default function ProjectOverview() {
  const stats = useDashboardStore((state) => state.stats);
  const project = useDashboardStore((state) => state.projects[0]); // AI Learning Platform
  const agents = useDashboardStore((state) => state.agents);
  const activities = useDashboardStore((state) => state.activities);

  // Subscribe to simulation loop
  useEffect(() => {
    const unsubscribe = useDashboardStore.getState().startSimulation();
    return () => unsubscribe();
  }, []);

  const getPipelineStatus = (agentId: string) => {
    const agent = agents.find((a) => a.id === agentId);
    if (!agent) return "Queued";
    if (
      agent.status === "Completed" ||
      agent.status === "Passed" ||
      agent.status === "Deployed"
    ) {
      return "Completed";
    }
    if (agent.status === "Waiting") {
      return "Queued";
    }
    return "Running";
  };

  const getPipelineDescription = (agentId: string, defaultDesc: string) => {
    const agent = agents.find((a) => a.id === agentId);
    if (!agent) return defaultDesc;
    if (
      agent.status === "Completed" ||
      agent.status === "Passed" ||
      agent.status === "Deployed"
    ) {
      return `${agent.name} completed successfully`;
    }
    if (agent.status === "Waiting") {
      return defaultDesc;
    }
    return agent.currentTask; // Show active task details
  };

  const pipeline = [
    {
      name: "Requirements",
      description: "Project requirements analyzed",
      icon: CheckCircle2,
      status: "Completed",
    },
    {
      name: "Architecture",
      description: getPipelineDescription("architecture", "System architecture generated"),
      icon: GitBranch,
      status: getPipelineStatus("architecture"),
    },
    {
      name: "Database",
      description: getPipelineDescription("database", "Database schema being designed"),
      icon: Database,
      status: getPipelineStatus("database"),
    },
    {
      name: "Backend",
      description: getPipelineDescription("backend", "REST APIs generation in progress"),
      icon: Code2,
      status: getPipelineStatus("backend"),
    },
    {
      name: "Testing",
      description: getPipelineDescription("testing", "Automated integration testing"),
      icon: TestTube2,
      status: getPipelineStatus("testing"),
    },
    {
      name: "Security",
      description: getPipelineDescription("security", "Security scanning and audit checks"),
      icon: ShieldCheck,
      status: getPipelineStatus("security"),
    },
    {
      name: "Deployment",
      description: getPipelineDescription("deployment", "Production environment deployment"),
      icon: Rocket,
      status: getPipelineStatus("deployment"),
    },
  ];

  return (
    <main className="min-h-screen bg-[var(--background)] text-[var(--foreground)] pb-12">
      <div className="relative mx-auto max-w-7xl px-5 py-8 sm:px-8 lg:py-10">

        {/* Header */}
        <motion.div
          initial={{ opacity: 0, y: 20 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{
            duration: 0.55,
            ease: [0.22, 1, 0.36, 1],
          }}
          className="
            flex
            flex-col
            gap-5
            lg:flex-row
            lg:items-center
            lg:justify-between
          "
        >
          <div>
            <div
              className="
                mb-3
                inline-flex
                items-center
                gap-2
                rounded-full
                border
                border-indigo-400/15
                bg-indigo-400/[0.06]
                px-3
                py-1.5
                text-[10px]
                font-semibold
                uppercase
                tracking-[0.16em]
                text-indigo-500
              "
            >
              <Activity className="h-3.5 w-3.5" />
              Project Overview
            </div>

            <h1 className="text-3xl font-semibold tracking-tight sm:text-4xl text-[var(--foreground)]">
              {project.name}
            </h1>

            <p className="mt-2 max-w-2xl text-sm leading-6 text-[var(--muted-foreground)]">
              {project.description}
            </p>
          </div>

          <Link
            to="/dashboard/agents"
            className="
              group
              inline-flex
              items-center
              justify-center
              gap-2
              rounded-xl
              bg-gradient-to-r
              from-indigo-500
              via-purple-500
              to-blue-500
              px-5
              py-3
              text-sm
              font-semibold
              text-white
              shadow-[0_0_30px_rgba(99,102,241,0.18)]
              transition-all
              duration-300
              hover:-translate-y-0.5
              hover:shadow-[0_0_40px_rgba(99,102,241,0.32)]
            "
          >
            Open Command Center
            <ArrowRight className="h-4 w-4 transition-transform duration-300 group-hover:translate-x-1" />
          </Link>
        </motion.div>

        {/* Project Stats */}
        <div className="mt-8 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <StatCard
            icon={Activity}
            label="Status"
            value={project.status}
            detail="AI team working"
            delay={0.05}
          />

          <StatCard
            icon={CheckCircle2}
            label="Progress"
            value={`${project.progress}%`}
            detail="Overall completion"
            delay={0.1}
          />

          <StatCard
            icon={Clock3}
            label="Build Time"
            value={stats.buildTime}
            detail="Current iteration average"
            delay={0.15}
          />

          <StatCard
            icon={Rocket}
            label="Deployment"
            value={project.progress === 100 ? "Active" : "Pending"}
            detail={project.progress === 100 ? "Live on cluster" : "Awaiting validation"}
            delay={0.2}
          />
        </div>

        {/* Main Grid */}
        <div className="mt-6 grid gap-6 xl:grid-cols-[minmax(0,1fr)_340px]">

          {/* Engineering Pipeline */}
          <motion.section
            initial={{ opacity: 0, y: 25 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{
              duration: 0.6,
              delay: 0.15,
              ease: [0.22, 1, 0.36, 1],
            }}
            className="
              rounded-3xl
              border
              border-[var(--border)]
              bg-[var(--surface)]
              p-5
              shadow-[0_20px_70px_var(--shadow)]
              backdrop-blur-2xl
              sm:p-6
            "
          >
            <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
              <div>
                <h2 className="text-base font-semibold text-[var(--foreground)]">
                  Engineering Pipeline
                </h2>

                <p className="mt-1 text-xs text-[var(--muted-foreground)]">
                  AI agents progressing through the development lifecycle
                </p>
              </div>

              <span
                className="
                  rounded-full
                  border
                  border-cyan-400/15
                  bg-cyan-400/[0.06]
                  px-3
                  py-1.5
                  text-[9px]
                  font-semibold
                  text-cyan-500
                "
              >
                {project.progress}% COMPLETE
              </span>
            </div>

            {/* Progress Bar */}
            <div className="mt-6">
              <div className="h-2 overflow-hidden rounded-full bg-[var(--surface-hover)]">
                <motion.div
                  animate={{ width: `${project.progress}%` }}
                  transition={{
                    duration: 0.5,
                    ease: "easeOut",
                  }}
                  className="
                    h-full
                    rounded-full
                    bg-gradient-to-r
                    from-indigo-500
                    via-purple-500
                    to-cyan-400
                  "
                />
              </div>
            </div>

            {/* Pipeline Items */}
            <div className="mt-6 space-y-3">
              {pipeline.map((item, index) => {
                const Icon = item.icon;
                const completed = item.status === "Completed";
                const running = item.status === "Running";

                return (
                  <motion.div
                    key={item.name}
                    initial={{ opacity: 0, x: -15 }}
                    animate={{ opacity: 1, x: 0 }}
                    transition={{
                      duration: 0.4,
                      delay: 0.25 + index * 0.06,
                    }}
                    className="
                      relative
                      flex
                      items-center
                      gap-4
                      rounded-2xl
                      border
                      border-[var(--border)]
                      bg-[var(--surface-hover)]
                      p-4
                      transition-all
                      duration-300
                      hover:border-indigo-400/20
                    "
                  >
                    {/* Connector */}
                    {index !== pipeline.length - 1 && (
                      <div
                        className="
                          absolute
                          bottom-[-13px]
                          left-[27px]
                          z-10
                          h-3
                          w-px
                          bg-[var(--border)]
                        "
                      />
                    )}

                    {/* Icon */}
                    <div
                      className={`
                        flex
                        h-11
                        w-11
                        shrink-0
                        items-center
                        justify-center
                        rounded-xl
                        border
                        ${
                          completed
                            ? "border-emerald-400/20 bg-emerald-400/10 text-emerald-500"
                            : running
                              ? "border-indigo-400/20 bg-indigo-400/10 text-indigo-500 ring-1 ring-indigo-500/25"
                              : "border-[var(--border)] bg-[var(--surface)] text-[var(--muted-foreground)]"
                        }
                      `}
                    >
                      <Icon className={`h-5 w-5 ${running ? 'animate-pulse' : ''}`} />
                    </div>

                    {/* Content */}
                    <div className="min-w-0 flex-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <h3 className="text-sm font-semibold text-[var(--foreground)]">
                          {item.name}
                        </h3>

                        <span
                          className={`
                            rounded-full
                            px-2
                            py-0.5
                            text-[8px]
                            font-semibold
                            uppercase
                            tracking-wider
                            ${
                              completed
                                ? "bg-emerald-400/10 text-emerald-500"
                                : running
                                  ? "bg-indigo-400/10 text-indigo-500"
                                  : "bg-[var(--surface)] text-[var(--subtle-foreground)]"
                            }
                          `}
                        >
                          {item.status}
                        </span>
                      </div>

                      <p className="mt-1 text-xs text-[var(--muted-foreground)]">
                        {item.description}
                      </p>
                    </div>

                    {running && (
                      <span className="h-2 w-2 shrink-0 animate-pulse rounded-full bg-indigo-500" />
                    )}

                    {completed && (
                      <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-500" />
                    )}
                  </motion.div>
                );
              })}
            </div>
          </motion.section>

          {/* Recent Activity */}
          <motion.aside
            initial={{ opacity: 0, x: 20 }}
            animate={{ opacity: 1, x: 0 }}
            transition={{
              duration: 0.6,
              delay: 0.2,
              ease: [0.22, 1, 0.36, 1],
            }}
            className="
              h-fit
              rounded-3xl
              border
              border-[var(--border)]
              bg-[var(--surface)]
              p-5
              shadow-[0_20px_70px_var(--shadow)]
              backdrop-blur-2xl
            "
          >
            <div className="flex items-center gap-3">
              <div
                className="
                  flex
                  h-9
                  w-9
                  items-center
                  justify-center
                  rounded-xl
                  bg-purple-500/10
                  text-purple-500
                "
              >
                <Activity className="h-4 w-4" />
              </div>

              <div>
                <h2 className="text-sm font-semibold text-[var(--foreground)]">
                  Recent Activity
                </h2>

                <p className="mt-0.5 text-xs text-[var(--muted-foreground)]">
                  Latest project events
                </p>
              </div>
            </div>

            {/* Activity List */}
            <div className="mt-6 space-y-5">
              <AnimatePresence initial={false}>
                {activities.slice(0, 5).map((item, index) => (
                  <motion.div
                    key={`${item.text}-${item.timestamp.getTime()}`}
                    initial={{ opacity: 0, x: 10 }}
                    animate={{ opacity: 1, x: 0 }}
                    exit={{ opacity: 0, scale: 0.95 }}
                    transition={{ duration: 0.3 }}
                    className="relative flex gap-3"
                  >
                    {index !== Math.min(activities.length, 5) - 1 && (
                      <div
                        className="
                          absolute
                          left-[7px]
                          top-4
                          h-[calc(100%+8px)]
                          w-px
                          bg-[var(--border)]
                        "
                      />
                    )}

                    <div
                      className="
                        relative
                        z-10
                        mt-1
                        h-3.5
                        w-3.5
                        shrink-0
                        rounded-full
                        border-2
                        border-cyan-400/30
                        bg-[var(--background)]
                      "
                    >
                      {index === 0 && (
                        <span className="absolute inset-0 animate-ping rounded-full bg-cyan-400/30" />
                      )}
                    </div>

                    <div className="min-w-0">
                      <p className="text-xs leading-5 text-[var(--foreground-secondary)] font-medium">
                        {item.text}
                      </p>

                      <p className="mt-1 text-[9px] text-[var(--subtle-foreground)]">
                        {item.time}
                      </p>
                    </div>
                  </motion.div>
                ))}
              </AnimatePresence>
            </div>

            {/* Project Health */}
            <div
              className={`
                mt-7
                rounded-2xl
                border
                p-4
                transition-all
                duration-500
                ${
                  project.status === "Completed"
                    ? "border-emerald-400/15 bg-emerald-400/[0.04]"
                    : "border-indigo-400/15 bg-indigo-400/[0.04]"
                }
              `}
            >
              <div className="flex items-center gap-2">
                <CheckCircle2 className={`h-4 w-4 ${project.status === "Completed" ? "text-emerald-500" : "text-indigo-400 animate-pulse"}`} />

                <p className={`text-[10px] font-semibold uppercase tracking-[0.13em] ${project.status === "Completed" ? "text-emerald-500" : "text-indigo-400"}`}>
                  {project.status === "Completed" ? "Build Finalized" : "Project Healthy"}
                </p>
              </div>

              <p className="mt-2 text-[10px] leading-5 text-[var(--muted-foreground)]">
                {project.status === "Completed"
                  ? "All deployment steps succeeded. Current build is active and live."
                  : "No blocking issues detected. AI team coordinating normal workflow iterations."}
              </p>
            </div>

            {/* Agent Activity */}
            <Link
              to="/dashboard/agents"
              className="
                mt-3
                flex
                w-full
                items-center
                justify-center
                gap-2
                rounded-xl
                border
                border-[var(--border)]
                bg-[var(--surface-hover)]
                px-4
                py-3
                text-xs
                font-semibold
                text-[var(--foreground-secondary)]
                transition-all
                duration-300
                hover:-translate-y-0.5
                hover:border-indigo-400/20
                hover:text-indigo-500
              "
            >
              View Agent Activity
              <ArrowRight className="h-3.5 w-3.5" />
            </Link>
          </motion.aside>
        </div>
      </div>
    </main>
  );
}

function StatCard({
  icon: Icon,
  label,
  value,
  detail,
  delay,
}: {
  icon: typeof Activity;
  label: string;
  value: string;
  detail: string;
  delay: number;
}) {
  return (
    <motion.div
      initial={{ opacity: 0, y: 20 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{
        duration: 0.5,
        delay,
        ease: [0.22, 1, 0.36, 1],
      }}
      className="
        rounded-2xl
        border
        border-[var(--border)]
        bg-[var(--surface)]
        p-5
        shadow-[0_12px_45px_var(--shadow)]
        backdrop-blur-xl
      "
    >
      <div
        className="
          flex
          h-9
          w-9
          items-center
          justify-center
          rounded-xl
          bg-indigo-500/10
          text-indigo-500
        "
      >
        <Icon className="h-4 w-4" />
      </div>

      <motion.p
        key={value}
        initial={{ opacity: 0.6, y: -2 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{ duration: 0.3 }}
        className="mt-5 text-xl font-semibold tracking-tight text-[var(--foreground)]"
      >
        {value}
      </motion.p>

      <p className="mt-1 text-xs font-medium text-[var(--foreground-secondary)]">
        {label}
      </p>

      <p className="mt-1 text-[10px] text-[var(--muted-foreground)]">
        {detail}
      </p>
    </motion.div>
  );
}