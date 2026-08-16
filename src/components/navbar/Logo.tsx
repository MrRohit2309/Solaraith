import { motion } from "framer-motion";
import { Sparkles } from "lucide-react";

interface LogoProps {
  compact?: boolean;
}

export default function Logo({ compact = false }: LogoProps) {
  return (
    <motion.div
      whileHover={{ scale: 1.02 }}
      className="group flex items-center gap-2.5"
    >
      <div className="relative flex h-9 w-9 items-center justify-center">
        <motion.div
          animate={{
            rotate: [0, 180, 360],
            scale: [1, 1.08, 1],
          }}
          transition={{
            rotate: {
              duration: 12,
              repeat: Infinity,
              ease: "linear",
            },
            scale: {
              duration: 3,
              repeat: Infinity,
              ease: "easeInOut",
            },
          }}
          className="
            absolute
            inset-0
            rounded-xl
            bg-gradient-to-br
            from-indigo-500
            via-purple-500
            to-cyan-400
            opacity-80
            blur-[7px]
          "
        />

        <div
          className="
            relative
            flex
            h-9
            w-9
            items-center
            justify-center
            rounded-xl
            border
            border-white/15
            bg-[#080d1c]/90
            shadow-[inset_0_1px_0_rgba(255,255,255,0.12)]
            backdrop-blur-xl
          "
        >
          <Sparkles className="h-4 w-4 text-cyan-200 transition-colors duration-300 group-hover:text-white" />
        </div>
      </div>

      {!compact && (
        <span
          className="
            text-lg
            font-semibold
            tracking-tight
            text-white
          "
        >
          Solaraith
        </span>
      )}
    </motion.div>
  );
}