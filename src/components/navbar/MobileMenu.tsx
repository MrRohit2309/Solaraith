import { AnimatePresence, motion } from "framer-motion";
import { Menu, X } from "lucide-react";
import { Link, useLocation } from "react-router-dom";
import { useState } from "react";

const links = [
  { label: "Features", href: "/features" },
  { label: "AI Agents", href: "/agents" },
  { label: "Workflow", href: "/workflow" },
  { label: "Pricing", href: "/pricing" },
  { label: "About", href: "/about" },
  { label: "Documentation", href: "/documentation" },
];

export default function MobileMenu() {
  const [open, setOpen] = useState(false);
  const location = useLocation();

  const closeMenu = () => setOpen(false);

  return (
    <>
      {/* Menu button */}
      <button
        type="button"
        onClick={() => setOpen((value) => !value)}
        aria-label={open ? "Close navigation menu" : "Open navigation menu"}
        aria-expanded={open}
        className="
          flex h-10 w-10 items-center justify-center
          rounded-xl
          border border-white/10
          bg-white/[0.04]
          text-white/70
          backdrop-blur-xl
          transition-all duration-300
          hover:border-white/20
          hover:bg-white/[0.08]
          hover:text-white
          lg:hidden
        "
      >
        {open ? (
          <X className="h-5 w-5" />
        ) : (
          <Menu className="h-5 w-5" />
        )}
      </button>

      <AnimatePresence>
        {open && (
          <>
            {/* Backdrop */}
            <motion.button
              type="button"
              aria-label="Close navigation menu"
              initial={{ opacity: 0 }}
              animate={{ opacity: 1 }}
              exit={{ opacity: 0 }}
              onClick={closeMenu}
              className="
                fixed inset-0 z-40
                bg-black/50
                backdrop-blur-sm
                lg:hidden
              "
            />

            {/* Mobile navigation */}
            <motion.div
              initial={{
                opacity: 0,
                y: -12,
                scale: 0.98,
              }}
              animate={{
                opacity: 1,
                y: 0,
                scale: 1,
              }}
              exit={{
                opacity: 0,
                y: -12,
                scale: 0.98,
              }}
              transition={{
                type: "spring",
                stiffness: 350,
                damping: 28,
              }}
              className="
                absolute
                left-4
                right-4
                top-[calc(100%+0.75rem)]
                z-50
                overflow-hidden
                rounded-2xl
                border border-white/10
                bg-[#0b1120]/90
                p-2
                shadow-[0_25px_80px_rgba(0,0,0,0.45)]
                backdrop-blur-2xl
                lg:hidden
              "
            >
              {/* Glass highlight */}
              <div
                className="
                  pointer-events-none
                  absolute inset-x-0 top-0 h-px
                  bg-gradient-to-r
                  from-transparent
                  via-white/25
                  to-transparent
                "
              />

              <nav className="relative flex flex-col gap-1">
                {links.map((link, index) => {
                  const isActive = location.pathname === link.href;

                  return (
                    <motion.div
                      key={link.href}
                      initial={{ opacity: 0, x: -12 }}
                      animate={{ opacity: 1, x: 0 }}
                      transition={{
                        delay: index * 0.04,
                        duration: 0.25,
                      }}
                    >
                      <Link
                        to={link.href}
                        onClick={closeMenu}
                        className={`
                          block rounded-xl px-4 py-3
                          text-sm font-medium
                          transition-all duration-300
                          ${
                            isActive
                              ? "border border-white/10 bg-white/[0.07] text-white"
                              : "text-white/55 hover:bg-white/[0.05] hover:text-white"
                          }
                        `}
                      >
                        {link.label}
                      </Link>
                    </motion.div>
                  );
                })}

                <div className="my-2 h-px bg-white/[0.08]" />

                <Link
                  to="/login"
                  onClick={closeMenu}
                  className="
                    rounded-xl px-4 py-3
                    text-sm font-medium
                    text-white/60
                    transition-colors
                    hover:bg-white/[0.05]
                    hover:text-white
                  "
                >
                  Sign In
                </Link>

                <Link
                  to="/dashboard"
                  onClick={closeMenu}
                  className="
                    rounded-xl
                    bg-gradient-to-r
                    from-indigo-500
                    via-purple-500
                    to-blue-500
                    px-4 py-3
                    text-center
                    text-sm
                    font-semibold
                    text-white
                    shadow-lg
                    shadow-indigo-500/20
                    transition-all
                    hover:shadow-indigo-500/30
                  "
                >
                  Launch Workspace
                </Link>
              </nav>
            </motion.div>
          </>
        )}
      </AnimatePresence>
    </>
  );
}