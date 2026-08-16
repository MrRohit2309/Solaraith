import { motion } from "framer-motion";
import {
  Code2,
  Globe2,
  Mail,
  MessageCircle,
} from "lucide-react";
import { Link } from "react-router-dom";

const links = {
  Product: ["Features", "Dashboard", "Documentation"],
  Platform: ["AI Agents", "Architecture", "Deployment"],
  Resources: ["GitHub", "API", "Support"],
};

export default function Footer() {
  return (
    <footer className="relative border-t border-white/10 bg-[#030611]">
      <div className="mx-auto max-w-7xl px-6 py-16 lg:px-8">
        <div className="grid gap-12 lg:grid-cols-[1.5fr_1fr_1fr_1fr]">

          {/* Brand */}
          <div>
            <Link
              to="/"
              className="inline-flex items-center gap-2 text-lg font-semibold text-white"
            >
              <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-gradient-to-br from-indigo-500 to-cyan-400 text-xs font-bold">
                S
              </span>

              Solaraith
            </Link>

            <p className="mt-5 max-w-sm text-sm leading-6 text-white/35">
              An AI-powered software development platform that transforms
              ideas into production-ready applications.
            </p>

            {/* Social / Contact */}
            <div className="mt-6 flex items-center gap-2">
              <a
                href="#"
                aria-label="GitHub"
                className="flex h-9 w-9 items-center justify-center rounded-lg border border-white/10 bg-white/[0.03] text-white/35 transition-all hover:border-white/20 hover:bg-white/[0.07] hover:text-white"
              >
                <Code2 className="h-4 w-4" />
              </a>

              <a
                href="#"
                aria-label="Website"
                className="flex h-9 w-9 items-center justify-center rounded-lg border border-white/10 bg-white/[0.03] text-white/35 transition-all hover:border-white/20 hover:bg-white/[0.07] hover:text-white"
              >
                <Globe2 className="h-4 w-4" />
              </a>

              <a
                href="#"
                aria-label="Community"
                className="flex h-9 w-9 items-center justify-center rounded-lg border border-white/10 bg-white/[0.03] text-white/35 transition-all hover:border-white/20 hover:bg-white/[0.07] hover:text-white"
              >
                <MessageCircle className="h-4 w-4" />
              </a>

              <a
                href="mailto:hello@solaraith.ai"
                aria-label="Email"
                className="flex h-9 w-9 items-center justify-center rounded-lg border border-white/10 bg-white/[0.03] text-white/35 transition-all hover:border-white/20 hover:bg-white/[0.07] hover:text-white"
              >
                <Mail className="h-4 w-4" />
              </a>
            </div>
          </div>

          {/* Footer Links */}
          {Object.entries(links).map(([title, items]) => (
            <div key={title}>
              <h3 className="text-sm font-semibold text-white/70">
                {title}
              </h3>

              <ul className="mt-5 space-y-3">
                {items.map((item) => (
                  <li key={item}>
                    <Link
                      to={
                        item === "Dashboard"
                          ? "/dashboard"
                          : item === "Features"
                            ? "/features"
                            : "#"
                      }
                      className="text-sm text-white/30 transition-colors hover:text-white/70"
                    >
                      {item}
                    </Link>
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </div>

        {/* Bottom */}
        <div className="mt-14 flex flex-col gap-4 border-t border-white/10 pt-7 text-xs text-white/25 sm:flex-row sm:items-center sm:justify-between">
          <p>
            © {new Date().getFullYear()} Solaraith. All rights reserved.
          </p>

          <div className="flex gap-5">
            <Link
              to="#"
              className="transition-colors hover:text-white/60"
            >
              Privacy
            </Link>

            <Link
              to="#"
              className="transition-colors hover:text-white/60"
            >
              Terms
            </Link>
          </div>
        </div>
      </div>

      {/* Bottom Glow */}
      <motion.div
        animate={{
          opacity: [0.2, 0.4, 0.2],
        }}
        transition={{
          duration: 5,
          repeat: Infinity,
          ease: "easeInOut",
        }}
        className="pointer-events-none absolute bottom-0 left-1/2 h-px w-1/2 -translate-x-1/2 bg-gradient-to-r from-transparent via-cyan-400/40 to-transparent"
      />
    </footer>
  );
}