import { motion } from "framer-motion";
import { ArrowRight, Play } from "lucide-react";
import { Link } from "react-router-dom";
import AIOrb from "./AIOrb";

export default function Hero() {
  return (
    <section
      className="
        relative
        flex
        min-h-screen
        items-center
        overflow-hidden
        bg-[var(--background)]
        pt-24
        transition-colors
        duration-300
      "
    >
      <div
        className="
          mx-auto
          grid
          w-full
          max-w-7xl
          items-center
          gap-12
          px-6
          py-20
          lg:grid-cols-2
          lg:px-8
        "
      >
        {/* Content */}
        <motion.div
          initial={{ opacity: 0, y: 35 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.8, ease: "easeOut" }}
          className="relative z-10 max-w-3xl"
        >
          {/* Badge */}
          <motion.div
            initial={{ opacity: 0, y: 15 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ delay: 0.15, duration: 0.6 }}
            className="
              mb-7
              inline-flex
              items-center
              gap-2
              rounded-full
              border
              border-cyan-400/20
              bg-[var(--surface)]
              px-4
              py-2
              text-sm
              text-[var(--foreground-secondary)]
              shadow-[0_8px_30px_var(--shadow)]
              backdrop-blur-xl
              transition-all
              duration-300
            "
          >
            <span
              className="
                h-2
                w-2
                animate-pulse
                rounded-full
                bg-cyan-400
                shadow-[0_0_12px_rgba(34,211,238,0.8)]
              "
            />

            Autonomous AI Software Engineering
          </motion.div>

          {/* Heading */}
          <motion.h1
            initial={{ opacity: 0, y: 25 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ delay: 0.25, duration: 0.8 }}
            className="
              text-5xl
              font-semibold
              leading-[1.05]
              tracking-[-0.04em]
              text-[var(--foreground)]
              sm:text-6xl
              lg:text-7xl
            "
          >
            Build Software with an{" "}
            <span
              className="
                bg-gradient-to-r
                from-indigo-400
                via-purple-400
                to-cyan-300
                bg-clip-text
                text-transparent
              "
            >
              Entire AI Engineering Team.
            </span>
          </motion.h1>

          {/* Description */}
          <motion.p
            initial={{ opacity: 0, y: 20 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ delay: 0.4, duration: 0.7 }}
            className="
              mt-7
              max-w-2xl
              text-base
              leading-7
              text-[var(--muted-foreground)]
              sm:text-lg
              sm:leading-8
            "
          >
            Transform your ideas into production-ready applications using
            specialized AI agents for architecture, development, databases,
            testing, security, documentation, and deployment.
          </motion.p>

          {/* CTA */}
          <motion.div
            initial={{ opacity: 0, y: 20 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ delay: 0.55, duration: 0.7 }}
            className="mt-9 flex flex-col gap-3 sm:flex-row"
          >
            {/* Start Building */}
            <Link
              to="/dashboard/new"
              className="
                group
                inline-flex
                items-center
                justify-center
                gap-2
                rounded-xl
                border
                border-indigo-400/20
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
              Start Building

              <ArrowRight
                className="
                  h-4
                  w-4
                  transition-transform
                  duration-300
                  group-hover:translate-x-1
                "
              />
            </Link>

            {/* Watch Demo */}
            <a
              href="#workflow"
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
              <Play className="h-4 w-4 fill-current" />
              Watch Demo
            </a>
          </motion.div>

          {/* Trust Line */}
          <motion.div
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            transition={{ delay: 0.8, duration: 0.8 }}
            className="
              mt-10
              flex
              flex-wrap
              items-center
              gap-x-6
              gap-y-2
              text-xs
              text-[var(--subtle-foreground)]
            "
          >
            <span>Architecture</span>
            <span>Development</span>
            <span>Testing</span>
            <span>Security</span>
            <span>Deployment</span>
          </motion.div>
        </motion.div>

        {/* AI Visual */}
        <motion.div
          initial={{ opacity: 0, scale: 0.85 }}
          animate={{ opacity: 1, scale: 1 }}
          transition={{
            delay: 0.35,
            duration: 1,
            ease: "easeOut",
          }}
          className="
            relative
            flex
            min-h-[480px]
            items-center
            justify-center
            lg:min-h-[620px]
          "
        >
          <AIOrb />
        </motion.div>
      </div>

      {/* Bottom Fade */}
      <div
        className="
          pointer-events-none
          absolute
          inset-x-0
          bottom-0
          h-40
          bg-gradient-to-t
          from-[var(--background)]
          to-transparent
        "
      />
    </section>
  );
}