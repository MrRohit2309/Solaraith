import { motion } from "framer-motion";

const particles = [
  { left: "8%", top: "15%", size: "h-3 w-3 sm:h-5 sm:w-5", color: "bg-indigo-300/60", glow: "shadow-[0_0_18px_rgba(129,140,248,0.32)]", duration: 18 },
  { left: "22%", top: "8%", size: "h-8 w-8 sm:h-10 sm:w-10", color: "bg-purple-400/30 blur-xl", glow: "", duration: 24 },
  { left: "42%", top: "18%", size: "h-2 w-2 sm:h-2.5 sm:w-2.5", color: "bg-cyan-300/70 blur-[1px]", glow: "shadow-[0_0_12px_rgba(103,232,249,0.45)]", duration: 15 },
  { left: "84%", top: "14%", size: "h-4 w-4 sm:h-6 sm:w-6", color: "bg-blue-300/60 blur-[1px]", glow: "shadow-[0_0_16px_rgba(147,197,253,0.35)]", duration: 21 },
  { left: "93%", top: "42%", size: "h-7 w-7 sm:h-9 sm:w-9", color: "bg-cyan-400/25 blur-xl", glow: "", duration: 18 },
  { left: "10%", top: "46%", size: "h-2.5 w-2.5 sm:h-3 sm:w-3", color: "bg-purple-300/70 blur-[1px]", glow: "shadow-[0_0_14px_rgba(216,180,254,0.4)]", duration: 16 },
  { left: "17%", top: "84%", size: "h-5 w-5 sm:h-7 sm:w-7", color: "bg-blue-400/45 blur-[1px]", glow: "shadow-[0_0_16px_rgba(96,165,250,0.3)]", duration: 22 },
  { left: "36%", top: "90%", size: "h-9 w-9 sm:h-10 sm:w-10", color: "bg-indigo-400/20 blur-2xl", glow: "", duration: 24 },
  { left: "67%", top: "84%", size: "h-2 w-2 sm:h-3 sm:w-3", color: "bg-cyan-300/70 blur-[1px]", glow: "shadow-[0_0_12px_rgba(103,232,249,0.42)]", duration: 15 },
  { left: "82%", top: "76%", size: "h-4 w-4 sm:h-5 sm:w-5", color: "bg-purple-300/60 blur-[1px]", glow: "shadow-[0_0_15px_rgba(216,180,254,0.35)]", duration: 20 },
  { left: "5%", top: "68%", size: "h-6 w-6 sm:h-8 sm:w-8", color: "bg-cyan-400/25 blur-xl", glow: "", duration: 21 },
  { left: "94%", top: "88%", size: "h-2.5 w-2.5 sm:h-3.5 sm:w-3.5", color: "bg-indigo-300/70 blur-[1px]", glow: "shadow-[0_0_14px_rgba(129,140,248,0.4)]", duration: 17 },
];

export default function AuthBackground() {
  return (
    <div
      aria-hidden="true"
      className="pointer-events-none absolute inset-0 overflow-hidden"
    >
      <div className="absolute inset-0 bg-[radial-gradient(circle_at_center,rgba(99,102,241,0.08),transparent_48%)]" />

      <motion.div
        initial={{ opacity: 0.08 }}
        animate={{
          x: [0, 30, 0, -20, 0],
          y: [0, -20, 10, 0, 0],
        }}
        transition={{ duration: 18, repeat: Infinity, ease: "easeInOut" }}
        className="absolute -left-32 top-[12%] h-[360px] w-[360px] rounded-full bg-indigo-500/[0.08] blur-[120px] sm:h-[480px] sm:w-[480px]"
      />

      <motion.div
        initial={{ opacity: 0.06 }}
        animate={{
          x: [0, -25, 15, 0],
          y: [0, 20, -15, 0],
        }}
        transition={{ duration: 22, repeat: Infinity, ease: "easeInOut" }}
        className="absolute -right-32 bottom-[8%] h-[340px] w-[340px] rounded-full bg-purple-500/[0.07] blur-[120px] sm:h-[460px] sm:w-[460px]"
      />

      <div className="absolute inset-0 opacity-[0.025] dark:opacity-[0.035] [background-image:linear-gradient(rgba(15,23,42,0.35)_1px,transparent_1px),linear-gradient(90deg,rgba(15,23,42,0.35)_1px,transparent_1px)] dark:[background-image:linear-gradient(rgba(255,255,255,0.8)_1px,transparent_1px),linear-gradient(90deg,rgba(255,255,255,0.8)_1px,transparent_1px)] [background-size:64px_64px]" />

      {particles.map((particle, index) => (
        <motion.span
          key={index}
          initial={{ opacity: 0.28 }}
          animate={{
            opacity: [0.28, 0.5, 0.35, 0.46, 0.28],
            x: [0, 25, -15, 10, 0],
            y: [0, -30, 15, -10, 0],
            scale: [1, 1.15, 0.95, 1.08, 1],
          }}
          transition={{
            duration: particle.duration,
            delay: index * 0.45,
            repeat: Infinity,
            ease: "easeInOut",
          }}
          className={`absolute rounded-full ${particle.size} ${particle.color} ${particle.glow}`}
          style={{ left: particle.left, top: particle.top }}
        />
      ))}
    </div>
  );
}