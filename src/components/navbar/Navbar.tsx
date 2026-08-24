import { Link, useLocation, useNavigate } from "react-router-dom";
import { motion } from "framer-motion";
import { ArrowUpRight } from "lucide-react";

import Logo from "./Logo";
import MobileMenu from "./MobileMenu";
import ThemeToggle from "./ThemeToggle";

const navItems = [
  {
    label: "Features",
    href: "#features",
  },
  {
    label: "AI Agents",
    href: "#agents",
  },
  {
    label: "Workflow",
    href: "#workflow",
  },
  {
    label: "Pricing",
    href: "#pricing",
  },
  {
    label: "About",
    href: "/about",
  },
  {
    label: "Documentation",
    href: "/documentation",
  },
];

export default function Navbar() {
  const location = useLocation();
  const navigate = useNavigate();

  const handleSectionNavigation = (
    event: React.MouseEvent<HTMLButtonElement>,
    href: string
  ) => {
    event.preventDefault();

    const id = href.substring(1);

    // Already on the landing page
    if (location.pathname === "/") {
      const target = document.getElementById(id);

      if (!target) return;

      const navbarOffset = 105;

      const targetTop =
        target.getBoundingClientRect().top +
        window.scrollY -
        navbarOffset;

      window.scrollTo({
        top: targetTop,
        behavior: "smooth",
      });

      // Update hash without triggering another navigation.
      window.history.replaceState(null, "", `#${id}`);

      return;
    }

    // Coming from About / Documentation / Dashboard.
    // Navigate to the landing page with the target section.
    navigate(`/#${id}`);
  };

  return (
    <header className="fixed inset-x-0 top-0 z-50 px-4 pt-4 sm:px-6 lg:px-8">
      <motion.nav
        initial={{
          opacity: 0,
          y: -20,
        }}
        animate={{
          opacity: 1,
          y: 0,
        }}
        transition={{
          duration: 0.5,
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
          border-[var(--border)]
          bg-[var(--surface)]
          px-3
          shadow-[0_12px_50px_var(--shadow)]
          backdrop-blur-2xl
          sm:px-4
        "
      >
        {/* Top Glass Reflection */}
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
          "
        />

        {/* Logo */}
        <Link
          to="/"
          aria-label="Solaraith home"
          className="relative z-10 shrink-0"
        >
          <Logo />
        </Link>

        {/* Desktop Navigation */}
        <nav className="relative z-10 hidden items-center gap-1 lg:flex">
          {navItems.map((item) => {
            const isSectionLink = item.href.startsWith("#");

            if (isSectionLink) {
              return (
                <button
                  key={item.label}
                  type="button"
                  onClick={(event) =>
                    handleSectionNavigation(event, item.href)
                  }
                  className="
                    rounded-lg
                    px-3
                    py-2
                    text-sm
                    font-medium
                    text-[var(--muted-foreground)]
                    transition-all
                    duration-300
                    hover:bg-[var(--surface-hover)]
                    hover:text-[var(--foreground)]
                  "
                >
                  {item.label}
                </button>
              );
            }

            return (
              <Link
                key={item.label}
                to={item.href}
                className="
                  rounded-lg
                  px-3
                  py-2
                  text-sm
                  font-medium
                  text-[var(--muted-foreground)]
                  transition-all
                  duration-300
                  hover:bg-[var(--surface-hover)]
                  hover:text-[var(--foreground)]
                "
              >
                {item.label}
              </Link>
            );
          })}
        </nav>

        {/* Right Actions */}
        <div className="relative z-10 flex items-center gap-2">
          {/* Theme Toggle */}
          <ThemeToggle />

          {/* Sign In */}
          <Link
            to="/login"
            className="
              hidden
              rounded-xl
              px-3
              py-2
              text-sm
              font-medium
              text-[var(--muted-foreground)]
              transition-all
              duration-300
              hover:text-[var(--foreground)]
              sm:inline-flex
            "
          >
            Sign In
          </Link>

          {/* Launch Workspace */}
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
            {/* Button Shine */}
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

            <span className="relative z-10">
              Launch Workspace
            </span>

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

          {/* Mobile Menu */}
          <MobileMenu />
        </div>
      </motion.nav>
    </header>
  );
}