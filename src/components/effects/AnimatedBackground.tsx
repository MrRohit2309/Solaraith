import { motion } from "framer-motion";

export default function AnimatedBackground() {
  return (
    <div className="pointer-events-none fixed inset-0 -z-10 overflow-hidden bg-[#050816]">
      {/* Main gradient */}
      <div
        className="
          absolute
          inset-0
          bg-[radial-gradient(circle_at_20%_20%,rgba(79,70,229,0.18),transparent_35%),radial-gradient(circle_at_80%_30%,rgba(124,58,237,0.15),transparent_35%),radial-gradient(circle_at_50%_90%,rgba(0,229,255,0.08),transparent_40%)]
        "
      />

      {/* Aurora */}
      <motion.div
        animate={{
          x: [0, 80, -40, 0],
          y: [0, -40, 60, 0],
          scale: [1, 1.15, 0.95, 1],
        }}
        transition={{
          duration: 18,
          repeat: Infinity,
          ease: "easeInOut",
        }}
        className="
          absolute
          -left-32
          top-10
          h-96
          w-96
          rounded-full
          bg-indigo-600/20
          blur-[120px]
        "
      />

      <motion.div
        animate={{
          x: [0, -70, 50, 0],
          y: [0, 50, -30, 0],
          scale: [1, 0.9, 1.15, 1],
        }}
        transition={{
          duration: 22,
          repeat: Infinity,
          ease: "easeInOut",
        }}
        className="
          absolute
          -right-32
          top-1/4
          h-96
          w-96
          rounded-full
          bg-purple-600/20
          blur-[120px]
        "
      />

      {/* Bottom cyan glow */}
      <motion.div
        animate={{
          x: [0, 60, -60, 0],
          opacity: [0.15, 0.25, 0.12, 0.15],
        }}
        transition={{
          duration: 16,
          repeat: Infinity,
          ease: "easeInOut",
        }}
        className="
          absolute
          bottom-[-10rem]
          left-1/2
          h-96
          w-[32rem]
          -translate-x-1/2
          rounded-full
          bg-cyan-400/20
          blur-[140px]
        "
      />

      {/* Subtle grid */}
      <div
        className="
          absolute
          inset-0
          opacity-[0.035]
          [background-image:linear-gradient(rgba(255,255,255,0.8)_1px,transparent_1px),linear-gradient(90deg,rgba(255,255,255,0.8)_1px,transparent_1px)]
          [background-size:64px_64px]
        "
      />

      {/* Vignette */}
      <div
        className="
          absolute
          inset-0
          bg-[radial-gradient(circle,transparent_30%,#050816_100%)]
        "
      />
    </div>
  );
}