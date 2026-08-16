import { Link } from "react-router-dom";
import { motion } from "framer-motion";
import { ArrowUpRight } from "lucide-react";

import Logo from "./Logo";
import NavLinks from "./NavLinks";
import MobileMenu from "./MobileMenu";

export default function Navbar() {
  return (
    <header className="fixed inset-x-0 top-0 z-50 px-4 pt-4 sm:px-6 lg:px-8">
      <motion.nav
        initial={{ opacity: 0, y: -20 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{
          duration: 0.6,
          ease: "easeOut",
        }}
        className="
          relative
          mx-auto
          flex
          h-16
          max-w-7xl
          items-center
          justify-between
          rounded-2xl
          border
          border-white/10
          bg-[#080d1c]/65
          px-3
          shadow-[0_12px_50px_rgba(0,0,0,0.25)]
          backdrop-blur-2xl
          sm:px-4
        "
      >
        {/* Top glass reflection */}
        <div
          className="
            pointer-events-none
            absolute
            inset-x-0
            top-0
            h-px
            bg-gradient-to-r
            from-transparent
            via-white/25
            to-transparent
          "
        />

        {/* Left */}
        <Link
          to="/"
          aria-label="Solaraith home"
          className="relative z-10 shrink-0"
        >
          <Logo />
        </Link>

        {/* Center */}
        <NavLinks />

        {/* Right */}
        <div className="relative z-10 flex items-center gap-2">
          <Link
            to="/login"
            className="
              hidden
              rounded-xl
              px-3
              py-2
              text-sm
              font-medium
              text-white/55
              transition-colors
              duration-300
              hover:text-white
              sm:inline-flex
            "
          >
            Sign In
          </Link>

          <Link
            to="/dashboard"
            className="
              group
              relative
              hidden
              items-center
              gap-1.5
              overflow-hidden
              rounded-xl
              border
              border-indigo-400/25
              bg-gradient-to-r
              from-indigo-500
              via-purple-500
              to-blue-500
              px-4
              py-2.5
              text-sm
              font-semibold
              text-white
              shadow-[0_0_25px_rgba(99,102,241,0.18)]
              transition-all
              duration-300
              hover:-translate-y-0.5
              hover:shadow-[0_0_35px_rgba(99,102,241,0.35)]
              sm:inline-flex
            "
          >
            <span
              className="
                pointer-events-none
                absolute
                inset-0
                -translate-x-full
                bg-gradient-to-r
                from-transparent
                via-white/15
                to-transparent
                transition-transform
                duration-700
                group-hover:translate-x-full
              "
            />

            <span className="relative z-10">Launch Workspace</span>

            <ArrowUpRight
              className="
                relative
                z-10
                h-4
                w-4
                transition-transform
                duration-300
                group-hover:-translate-y-0.5
                group-hover:translate-x-0.5
              "
            />
          </Link>

          <MobileMenu />
        </div>
      </motion.nav>
    </header>
  );
}