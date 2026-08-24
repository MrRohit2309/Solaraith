import { motion } from "framer-motion";
import MobileDashboardMenu from "./MobileDashboardMenu";
import ThemeToggle from "../navbar/ThemeToggle";
import {
  Bell,
  ChevronDown,
  Plus,
  Search,
  Sparkles,
} from "lucide-react";
import { Link } from "react-router-dom";

export default function DashboardHeader() {
  return (
    <motion.header
      initial={{ opacity: 0, y: -15 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{
        duration: 0.5,
        ease: [0.22, 1, 0.36, 1],
      }}
      className="
        sticky
        top-0
        z-30
        border-b
        border-[var(--border)]
        bg-[var(--background)]/80
        backdrop-blur-2xl
      "
    >
      <div className="flex h-16 items-center justify-between gap-4 px-4 sm:px-6">

        {/* Left */}
        <div className="flex min-w-0 items-center gap-3">

          {/* Mobile Menu */}
          <MobileDashboardMenu />

          <Link
            to="/"
            aria-label="Go to Solaraith home"
            className="flex min-w-0 items-center gap-3"
          >
            {/* Workspace Icon */}
            <div
              className="
                flex
                h-9
                w-9
                shrink-0
                items-center
                justify-center
                rounded-xl
                border
                border-indigo-400/20
                bg-indigo-500/10
                text-indigo-500
              "
            >
              <Sparkles className="h-4 w-4" />
            </div>

            {/* Workspace Name */}
            <div className="min-w-0">
              <p className="text-[10px] font-medium uppercase tracking-[0.15em] text-[var(--muted-foreground)]">
                Workspace
              </p>

              <h1 className="truncate text-sm font-semibold text-[var(--foreground)]">
                Solaraith AI
              </h1>
            </div>
          </Link>
        </div>

        {/* Search */}
        <div className="hidden max-w-md flex-1 md:block">
          <div
            className="
              flex
              h-10
              items-center
              gap-2
              rounded-xl
              border
              border-[var(--border)]
              bg-[var(--surface)]
              px-3
              text-[var(--muted-foreground)]
              transition-all
              duration-300
              focus-within:border-indigo-400/30
              focus-within:bg-[var(--surface-hover)]
            "
          >
            <Search className="h-4 w-4 shrink-0" />

            <input
              type="text"
              placeholder="Search projects, agents..."
              className="
                w-full
                bg-transparent
                text-xs
                text-[var(--foreground)]
                outline-none
                placeholder:text-[var(--muted-foreground)]
              "
            />

            <span
              className="
                hidden
                rounded-md
                border
                border-[var(--border)]
                bg-[var(--surface-hover)]
                px-1.5
                py-0.5
                text-[9px]
                sm:inline-block
              "
            >
              ⌘K
            </span>
          </div>
        </div>

        {/* Right */}
        <div className="flex items-center gap-2">

          <ThemeToggle />

          {/* New Project */}
          <Link
            to="/dashboard/new"
            className="
              group
              hidden
              items-center
              gap-2
              rounded-xl
              bg-gradient-to-r
              from-indigo-500
              via-purple-500
              to-blue-500
              px-4
              py-2.5
              text-xs
              font-semibold
              text-white
              shadow-[0_0_25px_rgba(99,102,241,0.15)]
              transition-all
              duration-300
              hover:-translate-y-0.5
              hover:shadow-[0_0_35px_rgba(99,102,241,0.3)]
              sm:inline-flex
            "
          >
            <Plus className="h-4 w-4 transition-transform duration-300 group-hover:rotate-90" />
            New Project
          </Link>

          {/* Notifications */}
          <button
            type="button"
            aria-label="Notifications"
            className="
              relative
              flex
              h-10
              w-10
              items-center
              justify-center
              rounded-xl
              border
              border-[var(--border)]
              bg-[var(--surface)]
              text-[var(--muted-foreground)]
              transition-all
              duration-300
              hover:bg-[var(--surface-hover)]
              hover:text-[var(--foreground)]
            "
          >
            <Bell className="h-4 w-4" />

            <span
              className="
                absolute
                right-2
                top-2
                h-1.5
                w-1.5
                rounded-full
                bg-cyan-400
                shadow-[0_0_8px_rgba(34,211,238,0.8)]
              "
            />
          </button>

          {/* Profile */}
          <button
            type="button"
            className="
              flex
              items-center
              gap-2
              rounded-xl
              border
              border-[var(--border)]
              bg-[var(--surface)]
              px-2
              py-1.5
              transition-all
              duration-300
              hover:bg-[var(--surface-hover)]
            "
          >
            <div
              className="
                flex
                h-7
                w-7
                items-center
                justify-center
                rounded-lg
                bg-gradient-to-br
                from-indigo-500
                to-purple-500
                text-[10px]
                font-bold
                text-white
              "
            >
              R
            </div>

            <div className="hidden text-left lg:block">
              <p className="text-[10px] font-semibold text-[var(--foreground)]">
                Rohit
              </p>

              <p className="text-[9px] text-[var(--muted-foreground)]">
                Developer
              </p>
            </div>

            <ChevronDown className="hidden h-3.5 w-3.5 text-[var(--muted-foreground)] lg:block" />
          </button>
        </div>
      </div>
    </motion.header>
  );
}