import { motion } from "framer-motion";
import {
  ArrowRight,
  BookOpen,
  BrainCircuit,
  Code2,
  Database,
  Rocket,
  ShieldCheck,
  Terminal,
  TestTube2,
} from "lucide-react";
import { Link } from "react-router-dom";

const sections = [
  {
    icon: BrainCircuit,
    title: "AI Engineering Team",
    description:
      "Solaraith coordinates specialized AI agents across the software development lifecycle.",
  },
  {
    icon: Code2,
    title: "Application Development",
    description:
      "Generate frontend interfaces, backend services, APIs, authentication, and business logic.",
  },
  {
    icon: Database,
    title: "Database Engineering",
    description:
      "Design schemas, relationships, indexes, and data models for your application.",
  },
  {
    icon: TestTube2,
    title: "Testing & QA",
    description:
      "Generate tests and validate application behavior before deployment.",
  },
  {
    icon: ShieldCheck,
    title: "Security",
    description:
      "Analyze vulnerabilities and apply secure development practices throughout the project.",
  },
  {
    icon: Rocket,
    title: "Deployment",
    description:
      "Prepare production-ready applications, deployment workflows, and infrastructure.",
  },
];

const steps = [
  "Describe your software idea",
  "Solaraith analyzes the requirements",
  "AI agents collaborate on the architecture",
  "Agents build and validate the application",
  "Review, test, and deploy your project",
];

/* =========================================================
   SMOOTH SECTION NAVIGATION
   ========================================================= */

function scrollToSection(id: string) {
  const element = document.getElementById(id);

  if (!element) return;

  element.scrollIntoView({
    behavior: "smooth",
    block: "start",
  });

  /* Keep URL hash without causing browser's default jump */
  window.history.replaceState(null, "", `#${id}`);
}

export default function Documentation() {
  return (
    <main className="min-h-screen bg-[var(--background)] text-[var(--foreground)]">
      {/* =====================================================
          HERO
          ===================================================== */}

      <section className="relative overflow-hidden border-b border-[var(--border)]">
        <div className="pointer-events-none absolute left-1/2 top-0 h-[500px] w-[700px] -translate-x-1/2 rounded-full bg-indigo-500/[0.08] blur-[140px]" />

        <div className="relative mx-auto max-w-7xl px-6 pb-20 pt-32 lg:px-8">
          <motion.div
            initial={{ opacity: 0, y: 30 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{
              duration: 0.8,
              ease: "easeOut",
            }}
            className="max-w-3xl"
          >
            {/* Badge */}
            <motion.div
              initial={{ opacity: 0, y: 15 }}
              animate={{ opacity: 1, y: 0 }}
              transition={{
                delay: 0.15,
                duration: 0.6,
              }}
              className="
                mb-6
                inline-flex
                items-center
                gap-2
                rounded-full
                border
                border-cyan-400/20
                bg-cyan-400/[0.06]
                px-4
                py-2
                text-xs
                font-medium
                uppercase
                tracking-[0.18em]
                text-cyan-500
                dark:text-cyan-300
              "
            >
              <BookOpen className="h-3.5 w-3.5" />
              Documentation
            </motion.div>

            {/* Heading */}
            <h1
              className="
                text-4xl
                font-semibold
                tracking-tight
                text-[var(--foreground)]
                sm:text-5xl
                lg:text-6xl
              "
            >
              Build with{" "}
              <span
                className="
                  bg-gradient-to-r
                  from-indigo-500
                  via-purple-500
                  to-cyan-400
                  bg-clip-text
                  text-transparent
                "
              >
                Solaraith.
              </span>
            </h1>

            {/* Description */}
            <p
              className="
                mt-6
                max-w-2xl
                text-base
                leading-7
                text-[var(--muted-foreground)]
                sm:text-lg
              "
            >
              Learn how Solaraith transforms software ideas into
              production-ready applications using specialized AI engineering
              agents.
            </p>

            {/* Hero Actions */}
            <div className="mt-8 flex flex-col gap-3 sm:flex-row">
              <Link
                to="/dashboard"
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
                  px-6
                  py-3.5
                  text-sm
                  font-semibold
                  text-white
                  shadow-[0_0_35px_rgba(99,102,241,0.2)]
                  transition-all
                  duration-300
                  hover:-translate-y-1
                  hover:shadow-[0_0_45px_rgba(99,102,241,0.4)]
                "
              >
                Open Workspace

                <ArrowRight className="h-4 w-4 transition-transform group-hover:translate-x-1" />
              </Link>

              <button
                type="button"
                onClick={() => scrollToSection("getting-started")}
                className="
                  inline-flex
                  items-center
                  justify-center
                  gap-2
                  rounded-xl
                  border
                  border-[var(--border)]
                  bg-[var(--surface)]
                  px-6
                  py-3.5
                  text-sm
                  font-medium
                  text-[var(--foreground-secondary)]
                  shadow-[0_8px_30px_var(--shadow)]
                  backdrop-blur-xl
                  transition-all
                  duration-300
                  hover:-translate-y-1
                  hover:border-[var(--border-strong)]
                  hover:bg-[var(--surface-hover)]
                  hover:text-[var(--foreground)]
                "
              >
                <Terminal className="h-4 w-4" />
                Getting Started
              </button>
            </div>
          </motion.div>
        </div>
      </section>

      {/* =====================================================
          MAIN DOCUMENTATION
          ===================================================== */}

      <section className="mx-auto max-w-7xl px-6 py-20 lg:px-8">
        <div className="grid gap-16 lg:grid-cols-[240px_1fr]">

          {/* =================================================
              SIDEBAR
              ================================================= */}

          <aside className="hidden lg:block">
            <div className="sticky top-28">
              <p
                className="
                  text-xs
                  font-semibold
                  uppercase
                  tracking-[0.18em]
                  text-[var(--subtle-foreground)]
                "
              >
                On this page
              </p>

              <nav className="mt-5 space-y-3 border-l border-[var(--border)] pl-4">
                <SidebarLink
                  label="Getting Started"
                  target="getting-started"
                />

                <SidebarLink
                  label="AI Agents"
                  target="agents"
                />

                <SidebarLink
                  label="Workflow"
                  target="workflow"
                />

                <SidebarLink
                  label="Architecture"
                  target="architecture"
                />
              </nav>
            </div>
          </aside>

          {/* =================================================
              CONTENT
              ================================================= */}

          <div className="max-w-4xl space-y-24">

            {/* =================================================
                GETTING STARTED
                ================================================= */}

            <motion.section
              id="getting-started"
              className="scroll-mt-28"
              initial={{ opacity: 0, y: 45 }}
              whileInView={{
                opacity: 1,
                y: 0,
              }}
              viewport={{
                once: true,
                amount: 0.15,
              }}
              transition={{
                duration: 0.7,
                ease: "easeOut",
              }}
            >
              <SectionTitle
                number="01"
                title="Getting Started"
                description="Start a new software project with a simple idea."
              />

              <motion.div
                initial={{ opacity: 0, y: 25 }}
                whileInView={{
                  opacity: 1,
                  y: 0,
                }}
                viewport={{
                  once: true,
                  amount: 0.15,
                }}
                transition={{
                  duration: 0.6,
                  delay: 0.1,
                }}
                className="
                  mt-8
                  rounded-2xl
                  border
                  border-[var(--border)]
                  bg-[var(--surface)]
                  p-6
                  shadow-[0_10px_45px_var(--shadow)]
                  backdrop-blur-xl
                "
              >
                <div className="flex items-start gap-4">
                  <div
                    className="
                      flex
                      h-10
                      w-10
                      shrink-0
                      items-center
                      justify-center
                      rounded-xl
                      border
                      border-indigo-400/20
                      bg-indigo-400/[0.08]
                    "
                  >
                    <Terminal className="h-5 w-5 text-indigo-500 dark:text-indigo-300" />
                  </div>

                  <div>
                    <h3 className="font-semibold text-[var(--foreground)]">
                      Describe your project
                    </h3>

                    <p className="mt-2 text-sm leading-6 text-[var(--muted-foreground)]">
                      Enter a clear description of the application you want to
                      build. Include the main functionality, target users,
                      required integrations, and technical requirements when
                      available.
                    </p>
                  </div>
                </div>

                <div
                  className="
                    mt-6
                    rounded-xl
                    border
                    border-[var(--border)]
                    bg-[var(--background-secondary)]
                    p-5
                    font-mono
                    text-sm
                    text-cyan-600
                    dark:text-cyan-300/80
                  "
                >
                  Build a task management application with user
                  authentication, projects, tasks, notifications, and a
                  PostgreSQL database.
                </div>
              </motion.div>
            </motion.section>

            {/* =================================================
                AI AGENTS
                ================================================= */}

            <motion.section
              id="agents"
              className="scroll-mt-28"
              initial={{ opacity: 0, y: 45 }}
              whileInView={{
                opacity: 1,
                y: 0,
              }}
              viewport={{
                once: true,
                amount: 0.15,
              }}
              transition={{
                duration: 0.7,
                ease: "easeOut",
              }}
            >
              <SectionTitle
                number="02"
                title="AI Agents"
                description="Specialized agents collaborate instead of relying on a single general-purpose workflow."
              />

              <div className="mt-8 grid gap-4 sm:grid-cols-2">
                {sections.map((item, index) => {
                  const Icon = item.icon;

                  return (
                    <motion.article
                      key={item.title}
                      initial={{
                        opacity: 0,
                        y: 25,
                      }}
                      whileInView={{
                        opacity: 1,
                        y: 0,
                      }}
                      viewport={{
                        once: true,
                        amount: 0.15,
                      }}
                      transition={{
                        duration: 0.5,
                        delay: index * 0.05,
                      }}
                      whileHover={{
                        y: -5,
                      }}
                      className="
                        group
                        rounded-2xl
                        border
                        border-[var(--border)]
                        bg-[var(--surface)]
                        p-5
                        shadow-[0_10px_45px_var(--shadow)]
                        backdrop-blur-xl
                        transition-all
                        duration-300
                        hover:border-[var(--border-strong)]
                        hover:bg-[var(--surface-hover)]
                      "
                    >
                      <div
                        className="
                          flex
                          h-10
                          w-10
                          items-center
                          justify-center
                          rounded-xl
                          border
                          border-[var(--border)]
                          bg-[var(--surface-hover)]
                        "
                      >
                        <Icon
                          className="
                            h-5
                            w-5
                            text-cyan-500
                            transition-colors
                            group-hover:text-indigo-500
                            dark:text-cyan-300
                            dark:group-hover:text-white
                          "
                        />
                      </div>

                      <h3 className="mt-5 text-base font-semibold text-[var(--foreground)]">
                        {item.title}
                      </h3>

                      <p className="mt-2 text-sm leading-6 text-[var(--muted-foreground)]">
                        {item.description}
                      </p>
                    </motion.article>
                  );
                })}
              </div>
            </motion.section>

            {/* =================================================
                WORKFLOW
                ================================================= */}

            <motion.section
              id="workflow"
              className="scroll-mt-28"
              initial={{ opacity: 0, y: 45 }}
              whileInView={{
                opacity: 1,
                y: 0,
              }}
              viewport={{
                once: true,
                amount: 0.15,
              }}
              transition={{
                duration: 0.7,
                ease: "easeOut",
              }}
            >
              <SectionTitle
                number="03"
                title="Workflow"
                description="The platform coordinates the complete software development lifecycle."
              />

              <div className="mt-8 space-y-3">
                {steps.map((step, index) => (
                  <motion.div
                    key={step}
                    initial={{
                      opacity: 0,
                      x: -20,
                    }}
                    whileInView={{
                      opacity: 1,
                      x: 0,
                    }}
                    viewport={{
                      once: true,
                      amount: 0.15,
                    }}
                    transition={{
                      duration: 0.45,
                      delay: index * 0.07,
                    }}
                    className="
                      flex
                      items-center
                      gap-4
                      rounded-xl
                      border
                      border-[var(--border)]
                      bg-[var(--surface)]
                      p-4
                    "
                  >
                    <span
                      className="
                        flex
                        h-9
                        w-9
                        shrink-0
                        items-center
                        justify-center
                        rounded-lg
                        bg-gradient-to-br
                        from-indigo-500/20
                        to-cyan-400/20
                        text-xs
                        font-semibold
                        text-cyan-600
                        dark:text-cyan-300
                      "
                    >
                      {String(index + 1).padStart(2, "0")}
                    </span>

                    <span className="text-sm text-[var(--foreground-secondary)]">
                      {step}
                    </span>
                  </motion.div>
                ))}
              </div>
            </motion.section>

            {/* =================================================
                ARCHITECTURE
                ================================================= */}

            <motion.section
              id="architecture"
              className="scroll-mt-28"
              initial={{ opacity: 0, y: 45 }}
              whileInView={{
                opacity: 1,
                y: 0,
              }}
              viewport={{
                once: true,
                amount: 0.15,
              }}
              transition={{
                duration: 0.7,
                ease: "easeOut",
              }}
            >
              <SectionTitle
                number="04"
                title="Architecture"
                description="A modular AI-driven architecture keeps each engineering responsibility isolated and coordinated."
              />

              <motion.div
                initial={{
                  opacity: 0,
                  scale: 0.98,
                  y: 20,
                }}
                whileInView={{
                  opacity: 1,
                  scale: 1,
                  y: 0,
                }}
                viewport={{
                  once: true,
                  amount: 0.15,
                }}
                transition={{
                  duration: 0.6,
                  delay: 0.1,
                }}
                className="
                  mt-8
                  overflow-hidden
                  rounded-2xl
                  border
                  border-[var(--border)]
                  bg-[var(--surface)]
                  shadow-[0_10px_45px_var(--shadow)]
                "
              >
                <div className="border-b border-[var(--border)] px-5 py-4">
                  <div className="flex items-center gap-2">
                    <span className="h-2 w-2 rounded-full bg-red-400/70" />
                    <span className="h-2 w-2 rounded-full bg-yellow-400/70" />
                    <span className="h-2 w-2 rounded-full bg-green-400/70" />
                  </div>
                </div>

                <div className="space-y-3 p-6 font-mono text-sm">
                  <ArchitectureRow
                    label="User Idea"
                    value="Project Requirements"
                  />

                  <ArchitectureRow
                    label="Orchestrator"
                    value="Agent Coordination"
                  />

                  <ArchitectureRow
                    label="AI Agents"
                    value="Design → Build → Test → Secure"
                  />

                  <ArchitectureRow
                    label="Validation"
                    value="Quality & Production Checks"
                  />

                  <ArchitectureRow
                    label="Output"
                    value="Production-Ready Application"
                  />
                </div>
              </motion.div>
            </motion.section>

            {/* =================================================
                CTA
                ================================================= */}

            <motion.section
              initial={{
                opacity: 0,
                y: 30,
              }}
              whileInView={{
                opacity: 1,
                y: 0,
              }}
              viewport={{
                once: true,
                amount: 0.15,
              }}
              transition={{
                duration: 0.7,
              }}
            >
              <div
                className="
                  relative
                  overflow-hidden
                  rounded-2xl
                  border
                  border-indigo-400/20
                  bg-gradient-to-br
                  from-indigo-500/[0.08]
                  via-purple-500/[0.05]
                  to-cyan-400/[0.06]
                  p-8
                  sm:p-10
                "
              >
                <div className="relative z-10">
                  <h2 className="text-2xl font-semibold text-[var(--foreground)]">
                    Ready to build?
                  </h2>

                  <p className="mt-3 max-w-xl text-sm leading-6 text-[var(--muted-foreground)]">
                    Open the Solaraith workspace and turn your next software
                    idea into a structured engineering project.
                  </p>

                  <Link
                    to="/dashboard"
                    className="
                      group
                      mt-6
                      inline-flex
                      items-center
                      gap-2
                      rounded-xl
                      bg-[var(--foreground)]
                      px-5
                      py-3
                      text-sm
                      font-semibold
                      text-[var(--background)]
                      transition-all
                      hover:-translate-y-1
                      hover:opacity-90
                    "
                  >
                    Open Workspace

                    <ArrowRight className="h-4 w-4 transition-transform group-hover:translate-x-1" />
                  </Link>
                </div>
              </div>
            </motion.section>
          </div>
        </div>
      </section>
    </main>
  );
}

/* =========================================================
   SIDEBAR LINK
   ========================================================= */

function SidebarLink({
  label,
  target,
}: {
  label: string;
  target: string;
}) {
  return (
    <button
      type="button"
      onClick={() => scrollToSection(target)}
      className="
        block
        w-full
        text-left
        text-sm
        text-[var(--muted-foreground)]
        transition-all
        duration-300
        hover:translate-x-1
        hover:text-[var(--foreground)]
      "
    >
      {label}
    </button>
  );
}

/* =========================================================
   SECTION TITLE
   ========================================================= */

function SectionTitle({
  number,
  title,
  description,
}: {
  number: string;
  title: string;
  description: string;
}) {
  return (
    <motion.div
      initial={{
        opacity: 0,
        y: 20,
      }}
      whileInView={{
        opacity: 1,
        y: 0,
      }}
      viewport={{
        once: true,
        amount: 0.2,
      }}
      transition={{
        duration: 0.55,
        ease: "easeOut",
      }}
    >
      <div
        className="
          text-xs
          font-semibold
          uppercase
          tracking-[0.18em]
          text-cyan-600
          dark:text-cyan-300/70
        "
      >
        {number}
      </div>

      <h2
        className="
          mt-3
          text-3xl
          font-semibold
          tracking-tight
          text-[var(--foreground)]
        "
      >
        {title}
      </h2>

      <p
        className="
          mt-3
          max-w-2xl
          text-base
          leading-7
          text-[var(--muted-foreground)]
        "
      >
        {description}
      </p>
    </motion.div>
  );
}

/* =========================================================
   ARCHITECTURE ROW
   ========================================================= */

function ArchitectureRow({
  label,
  value,
}: {
  label: string;
  value: string;
}) {
  return (
    <motion.div
      whileHover={{
        x: 4,
      }}
      transition={{
        duration: 0.2,
      }}
      className="
        flex
        flex-col
        gap-1
        rounded-lg
        border
        border-[var(--border)]
        bg-[var(--surface-hover)]
        px-4
        py-3
        sm:flex-row
        sm:items-center
        sm:justify-between
      "
    >
      <span className="text-indigo-600 dark:text-indigo-300/80">
        {label}
      </span>

      <span className="text-[var(--muted-foreground)]">
        {value}
      </span>
    </motion.div>
  );
}