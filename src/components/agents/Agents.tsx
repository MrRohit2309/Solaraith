import { motion, type Variants } from "framer-motion";

import {
  Bot,
  BrainCircuit,
  Code2,
  Database,
  FileCheck2,
  GitPullRequest,
  LockKeyhole,
  Rocket,
  ShieldCheck,
  TestTube2,
} from "lucide-react";

const agents = [
  {
    name: "Solution Architect",
    description:
      "Designs scalable system architecture and technical blueprints.",
    icon: BrainCircuit,
    status: "Architecting",
    color: "from-indigo-400 to-blue-400",
  },
  {
    name: "Backend Agent",
    description:
      "Builds APIs, business logic, authentication, and services.",
    icon: Code2,
    status: "Generating",
    color: "from-purple-400 to-indigo-400",
  },
  {
    name: "Frontend Agent",
    description:
      "Creates responsive React interfaces and reusable components.",
    icon: Bot,
    status: "Building",
    color: "from-cyan-300 to-blue-400",
  },
  {
    name: "Database Agent",
    description:
      "Designs schemas, relationships, indexes, and data models.",
    icon: Database,
    status: "Designing",
    color: "from-blue-400 to-cyan-300",
  },
  {
    name: "QA Agent",
    description:
      "Generates tests and validates application behavior.",
    icon: TestTube2,
    status: "Testing",
    color: "from-emerald-300 to-cyan-300",
  },
  {
    name: "Security Agent",
    description:
      "Analyzes vulnerabilities and applies secure coding practices.",
    icon: ShieldCheck,
    status: "Securing",
    color: "from-orange-300 to-red-400",
  },
  {
    name: "Code Review Agent",
    description:
      "Reviews generated code for bugs, quality, and optimization.",
    icon: GitPullRequest,
    status: "Reviewing",
    color: "from-violet-300 to-purple-400",
  },
  {
    name: "Documentation Agent",
    description:
      "Creates README files, API documentation, and setup guides.",
    icon: FileCheck2,
    status: "Documenting",
    color: "from-sky-300 to-indigo-400",
  },
  {
    name: "DevOps Agent",
    description:
      "Prepares containers, CI/CD pipelines, and deployment workflows.",
    icon: Rocket,
    status: "Deploying",
    color: "from-fuchsia-300 to-purple-400",
  },
  {
    name: "Security Reviewer",
    description:
      "Performs final production-readiness and security checks.",
    icon: LockKeyhole,
    status: "Validating",
    color: "from-cyan-300 to-emerald-300",
  },
];

const containerVariants: Variants = {
  hidden: {},
  visible: {
    transition: {
      staggerChildren: 0.08,
    },
  },
};

const cardVariants: Variants = {
  hidden: {
    opacity: 0,
    y: 30,
  },
  visible: {
    opacity: 1,
    y: 0,
    transition: {
      duration: 0.55,
      ease: "easeOut",
    },
  },
};

export default function Agents() {
  return (
    <section
      id="agents"
      className="
        relative
        scroll-mt-24
        bg-[var(--background)]
        py-28
        sm:py-36
      "
    >
      <div className="mx-auto max-w-7xl px-6 lg:px-8">
        {/* Section Heading */}
        <motion.div
          initial={{ opacity: 0, y: 25 }}
          whileInView={{ opacity: 1, y: 0 }}
          viewport={{ once: true, amount: 0.25 }}
          transition={{ duration: 0.7 }}
          className="mx-auto mb-16 max-w-3xl text-center"
        >
          <div
            className="
              mb-5
              inline-flex
              items-center
              gap-2
              rounded-full
              border
              border-indigo-400/20
              bg-indigo-400/10
              px-3
              py-1.5
              text-xs
              font-medium
              uppercase
              tracking-[0.18em]
              text-indigo-500
              dark:text-indigo-300
            "
          >
            <span className="h-1.5 w-1.5 animate-pulse rounded-full bg-cyan-400 shadow-[0_0_10px_rgba(0,229,255,0.8)]" />
            AI Engineering Team
          </div>

          <h2
            className="
              text-3xl
              font-semibold
              tracking-tight
              text-[var(--foreground)]
              sm:text-4xl
              lg:text-5xl
            "
          >
            Every engineering role.
            <br />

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
              Working together.
            </span>
          </h2>

          <p
            className="
              mt-5
              text-base
              leading-7
              text-[var(--muted-foreground)]
              sm:text-lg
            "
          >
            Solaraith coordinates specialized AI agents across the complete
            software development lifecycle.
          </p>
        </motion.div>

        {/* Bento Grid */}
        <motion.div
          variants={containerVariants}
          initial="hidden"
          whileInView="visible"
          viewport={{ once: true, amount: 0.1 }}
          className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4"
        >
          {agents.map((agent, index) => {
            const Icon = agent.icon;

            return (
              <motion.article
                key={agent.name}
                variants={cardVariants}
                whileHover={{
                  y: -7,
                  scale: 1.015,
                  transition: {
                    duration: 0.25,
                  },
                }}
                className={`
                  group
                  relative
                  overflow-hidden
                  rounded-2xl
                  border
                  border-[var(--border)]
                  bg-[var(--surface)]
                  p-6
                  backdrop-blur-xl
                  shadow-[0_10px_45px_var(--shadow)]
                  transition-all
                  duration-300
                  hover:border-[var(--border-strong)]
                  hover:bg-[var(--surface-hover)]
                  ${
                    index === 0 || index === 5
                      ? "lg:col-span-2"
                      : ""
                  }
                `}
              >
                {/* Hover Glow */}
                <div
                  className={`
                    pointer-events-none
                    absolute
                    -right-16
                    -top-16
                    h-36
                    w-36
                    rounded-full
                    bg-gradient-to-br
                    ${agent.color}
                    opacity-0
                    blur-3xl
                    transition-opacity
                    duration-500
                    group-hover:opacity-15
                  `}
                />

                {/* Top Highlight */}
                <div
                  className="
                    pointer-events-none
                    absolute
                    inset-x-0
                    top-0
                    h-px
                    bg-gradient-to-r
                    from-transparent
                    via-indigo-400/30
                    to-transparent
                    opacity-0
                    transition-opacity
                    duration-300
                    group-hover:opacity-100
                  "
                />

                <div className="relative z-10">
                  {/* Icon + Status */}
                  <div className="mb-8 flex items-center justify-between">
                    <div
                      className="
                        flex
                        h-11
                        w-11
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
                          text-[var(--foreground-secondary)]
                          transition-colors
                          duration-300
                          group-hover:text-cyan-500
                          dark:group-hover:text-cyan-300
                        "
                      />
                    </div>

                    <div
                      className="
                        flex
                        items-center
                        gap-2
                        text-xs
                        text-[var(--subtle-foreground)]
                      "
                    >
                      <span className="h-1.5 w-1.5 animate-pulse rounded-full bg-emerald-400" />
                      {agent.status}
                    </div>
                  </div>

                  {/* Agent Name */}
                  <h3
                    className="
                      text-lg
                      font-semibold
                      text-[var(--foreground)]
                    "
                  >
                    {agent.name}
                  </h3>

                  {/* Description */}
                  <p
                    className="
                      mt-2
                      max-w-sm
                      text-sm
                      leading-6
                      text-[var(--muted-foreground)]
                    "
                  >
                    {agent.description}
                  </p>

                  {/* Activity Indicator */}
                  <div className="mt-6 flex items-center gap-1.5">
                    <span className="h-1 w-8 rounded-full bg-indigo-400/60" />
                    <span className="h-1 w-5 rounded-full bg-purple-400/40" />
                    <span className="h-1 w-3 rounded-full bg-cyan-400/30" />

                    <span
                      className="
                        ml-auto
                        text-[10px]
                        uppercase
                        tracking-wider
                        text-[var(--subtle-foreground)]
                      "
                    >
                      Agent Active
                    </span>
                  </div>
                </div>
              </motion.article>
            );
          })}
        </motion.div>
      </div>
    </section>
  );
}