import { motion } from "framer-motion";
import { Link } from "react-router-dom";
import {
  Activity,
  ArrowRight,
  BrainCircuit,
  CheckCircle2,
  CircleDot,
  Code2,
  Database,
  GitBranch,
  LockKeyhole,
  Rocket,
  ShieldCheck,
  Terminal,
  TestTube2,
  Zap,
} from "lucide-react";

const agents = [
  {
    name: "Requirement Agent",
    description: "Analyzing project requirements",
    icon: BrainCircuit,
    status: "Thinking",
    progress: 82,
  },
  {
    name: "Architecture Agent",
    description: "Designing system architecture",
    icon: GitBranch,
    status: "Generating",
    progress: 71,
  },
  {
    name: "Backend Agent",
    description: "Generating REST APIs",
    icon: Code2,
    status: "Generating",
    progress: 64,
  },
  {
    name: "Database Agent",
    description: "Building database schema",
    icon: Database,
    status: "Generating",
    progress: 48,
  },
  {
    name: "Testing Agent",
    description: "Creating automated tests",
    icon: TestTube2,
    status: "Reviewing",
    progress: 76,
  },
  {
    name: "Security Agent",
    description: "Scanning application security",
    icon: ShieldCheck,
    status: "Scanning",
    progress: 91,
  },
  {
    name: "Deployment Agent",
    description: "Preparing production environment",
    icon: Rocket,
    status: "Deploying",
    progress: 38,
  },
];

const activity = [
  {
    time: "Just now",
    text: "Requirement Agent analyzed project requirements",
  },
  {
    time: "12 sec ago",
    text: "Architecture Agent created initial system design",
  },
  {
    time: "24 sec ago",
    text: "Backend Agent started generating REST APIs",
  },
  {
    time: "41 sec ago",
    text: "Database Agent initialized schema generation",
  },
];

export default function AgentCommandCenter() {
  return (
    <main className="min-h-screen bg-[var(--background)] text-[var(--foreground)]">
      {/* Ambient background */}
      <div className="pointer-events-none fixed inset-0 overflow-hidden">
        <div className="absolute left-[10%] top-[5%] h-[420px] w-[420px] rounded-full bg-indigo-500/[0.06] blur-[140px]" />
        <div className="absolute right-[5%] top-[35%] h-[380px] w-[380px] rounded-full bg-cyan-500/[0.05] blur-[130px]" />
      </div>

      <div className="relative mx-auto max-w-7xl px-5 py-8 sm:px-8 lg:py-10">
        {/* Header */}
        <motion.div
          initial={{ opacity: 0, y: 20 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.6 }}
          className="flex flex-col gap-5 lg:flex-row lg:items-center lg:justify-between"
        >
          <div>
            <div className="mb-3 inline-flex items-center gap-2 rounded-full border border-cyan-400/15 bg-cyan-400/[0.06] px-3 py-1.5 text-[10px] font-semibold uppercase tracking-[0.17em] text-cyan-500">
              <Zap className="h-3.5 w-3.5" />
              Live Agent Command Center
            </div>

            <h1 className="text-3xl font-semibold tracking-tight sm:text-4xl">
              Watch your AI team
              <br />
              <span className="bg-gradient-to-r from-indigo-500 via-purple-500 to-cyan-400 bg-clip-text text-transparent">
                build in real time.
              </span>
            </h1>

            <p className="mt-3 max-w-2xl text-sm leading-6 text-[var(--muted-foreground)] sm:text-base">
              Every specialized agent works independently while coordinating
              with the rest of the engineering pipeline.
            </p>
          </div>

          {/* System status */}
          <div className="flex items-center gap-2">
            <div className="flex items-center gap-2 rounded-xl border border-emerald-400/15 bg-emerald-400/[0.06] px-4 py-2.5">
              <span className="h-2 w-2 animate-pulse rounded-full bg-emerald-400" />
              <span className="text-xs font-semibold text-emerald-500">
                System Online
              </span>
            </div>

            <div className="rounded-xl border border-[var(--border)] bg-[var(--surface)] px-4 py-2.5 text-xs font-medium text-[var(--muted-foreground)]">
              7 Agents Active
            </div>
          </div>
        </motion.div>

        {/* Main grid */}
        <div className="mt-8 grid gap-6 xl:grid-cols-[minmax(0,1fr)_320px]">
          {/* Agent panel */}
          <motion.section
            initial={{ opacity: 0, y: 25 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.65, delay: 0.1 }}
            className="rounded-3xl border border-[var(--border)] bg-[var(--surface)] p-5 shadow-[0_20px_70px_var(--shadow)] backdrop-blur-2xl sm:p-6"
          >
            {/* Panel header */}
            <div className="flex flex-col gap-4 border-b border-[var(--border)] pb-5 sm:flex-row sm:items-center sm:justify-between">
              <div className="flex items-center gap-3">
                <div className="flex h-10 w-10 items-center justify-center rounded-xl border border-cyan-400/15 bg-cyan-400/[0.07] text-cyan-500">
                  <BrainCircuit className="h-5 w-5" />
                </div>

                <div>
                  <h2 className="text-sm font-semibold">
                    Solaraith Engineering Core
                  </h2>
                  <p className="mt-0.5 text-xs text-[var(--muted-foreground)]">
                    Autonomous software development pipeline
                  </p>
                </div>
              </div>

              <div className="flex items-center gap-2 text-[10px] text-[var(--muted-foreground)]">
                <Activity className="h-3.5 w-3.5 text-cyan-500" />
                Processing project
              </div>
            </div>

            {/* Agents */}
            <div className="mt-5 grid gap-3 md:grid-cols-2 xl:grid-cols-3">
              {agents.map((agent, index) => {
                const Icon = agent.icon;

                return (
                  <motion.article
                    key={agent.name}
                    initial={{ opacity: 0, y: 15 }}
                    animate={{ opacity: 1, y: 0 }}
                    transition={{
                      duration: 0.45,
                      delay: 0.15 + index * 0.06,
                    }}
                    className="group rounded-2xl border border-[var(--border)] bg-[var(--surface-hover)] p-4 transition-all duration-300 hover:-translate-y-1 hover:border-indigo-400/20"
                  >
                    <div className="flex items-start justify-between gap-3">
                      <div className="flex h-9 w-9 items-center justify-center rounded-xl border border-[var(--border)] bg-[var(--surface)] text-indigo-500">
                        <Icon className="h-4 w-4" />
                      </div>

                      <div className="flex items-center gap-1.5 text-[9px] font-medium uppercase tracking-wider text-[var(--muted-foreground)]">
                        <CircleDot className="h-3 w-3 text-cyan-500" />
                        {agent.status}
                      </div>
                    </div>

                    <h3 className="mt-4 text-xs font-semibold">
                      {agent.name}
                    </h3>

                    <p className="mt-1 text-[10px] text-[var(--muted-foreground)]">
                      {agent.description}
                    </p>

                    <div className="mt-5">
                      <div className="mb-2 flex items-center justify-between">
                        <span className="text-[9px] uppercase tracking-wider text-[var(--subtle-foreground)]">
                          Progress
                        </span>

                        <span className="text-[9px] font-medium text-[var(--muted-foreground)]">
                          {agent.progress}%
                        </span>
                      </div>

                      <div className="h-1.5 overflow-hidden rounded-full bg-black/[0.06] dark:bg-white/[0.06]">
                        <motion.div
                          initial={{ width: 0 }}
                          animate={{ width: `${agent.progress}%` }}
                          transition={{
                            duration: 1,
                            delay: 0.3 + index * 0.08,
                            ease: "easeOut",
                          }}
                          className="h-full rounded-full bg-gradient-to-r from-indigo-500 via-purple-500 to-cyan-400"
                        />
                      </div>
                    </div>
                  </motion.article>
                );
              })}
            </div>

            {/* Pipeline summary */}
            <div className="mt-5 grid gap-3 sm:grid-cols-3">
              <div className="rounded-2xl border border-[var(--border)] bg-[var(--surface-hover)] p-4">
                <p className="text-[9px] uppercase tracking-[0.15em] text-[var(--subtle-foreground)]">
                  Pipeline
                </p>
                <p className="mt-2 text-xs font-semibold">
                  Development
                </p>
              </div>

              <div className="rounded-2xl border border-[var(--border)] bg-[var(--surface-hover)] p-4">
                <p className="text-[9px] uppercase tracking-[0.15em] text-[var(--subtle-foreground)]">
                  Current Task
                </p>
                <p className="mt-2 truncate text-xs font-semibold">
                  Building Application
                </p>
              </div>

              <div className="rounded-2xl border border-cyan-400/15 bg-cyan-400/[0.04] p-4">
                <p className="text-[9px] uppercase tracking-[0.15em] text-[var(--subtle-foreground)]">
                  Overall Progress
                </p>
                <p className="mt-2 text-xs font-semibold text-cyan-500">
                  68% Complete
                </p>
              </div>
            </div>
          </motion.section>

          {/* Activity panel */}
          <motion.aside
            initial={{ opacity: 0, x: 20 }}
            animate={{ opacity: 1, x: 0 }}
            transition={{ duration: 0.65, delay: 0.2 }}
            className="h-fit rounded-3xl border border-[var(--border)] bg-[var(--surface)] p-5 shadow-[0_20px_70px_var(--shadow)] backdrop-blur-2xl"
          >
            <div className="flex items-center gap-3">
              <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-purple-500/10 text-purple-500">
                <Terminal className="h-4 w-4" />
              </div>

              <div>
                <h2 className="text-sm font-semibold">
                  Live Activity
                </h2>
                <p className="mt-0.5 text-xs text-[var(--muted-foreground)]">
                  Agent execution stream
                </p>
              </div>
            </div>

            <div className="mt-6 space-y-5">
              {activity.map((item, index) => (
                <div
                  key={`${item.time}-${index}`}
                  className="relative flex gap-3"
                >
                  {index !== activity.length - 1 && (
                    <div className="absolute left-[7px] top-4 h-full w-px bg-[var(--border)]" />
                  )}

                  <div className="relative z-10 mt-1 h-3.5 w-3.5 shrink-0 rounded-full border-2 border-cyan-400/30 bg-[var(--background)]">
                    {index === 0 && (
                      <span className="absolute inset-0 animate-ping rounded-full bg-cyan-400/30" />
                    )}
                  </div>

                  <div className="min-w-0">
                    <p className="text-xs leading-5 text-[var(--foreground-secondary)]">
                      {item.text}
                    </p>

                    <p className="mt-1 text-[9px] text-[var(--subtle-foreground)]">
                      {item.time}
                    </p>
                  </div>
                </div>
              ))}
            </div>

            {/* Security */}
            <div className="mt-7 rounded-2xl border border-emerald-400/15 bg-emerald-400/[0.04] p-4">
              <div className="flex items-center gap-2">
                <LockKeyhole className="h-3.5 w-3.5 text-emerald-500" />

                <p className="text-[10px] font-semibold uppercase tracking-[0.13em] text-emerald-500">
                  Secure Pipeline
                </p>
              </div>

              <p className="mt-2 text-[10px] leading-5 text-[var(--muted-foreground)]">
                Security checks and validation run throughout the engineering
                workflow.
              </p>
            </div>

            {/* Completion */}
            <div className="mt-3 flex items-center gap-2 rounded-xl border border-[var(--border)] bg-[var(--surface-hover)] px-3 py-2.5">
              <CheckCircle2 className="h-3.5 w-3.5 text-emerald-500" />

              <span className="text-[10px] text-[var(--muted-foreground)]">
                Agents coordinating normally
              </span>
            </div>
          </motion.aside>
        </div>
      </div>

      <div className="mt-8 flex justify-end">
  <Link
    to="/dashboard/project"
    className="
      group
      inline-flex
      items-center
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
      shadow-[0_0_25px_rgba(99,102,241,0.18)]
      transition-all
      duration-300
      hover:-translate-y-0.5
      hover:shadow-[0_0_35px_rgba(99,102,241,0.35)]
    "
  >
    View Project Overview
    <ArrowRight className="h-4 w-4 transition-transform duration-300 group-hover:translate-x-1" />
  </Link>
</div>
    </main>
  );
}