import { Outlet } from "react-router-dom";
import { Navbar } from "../components/navbar";
import AnimatedBackground from "../components/effects/AnimatedBackground";

export default function MainLayout() {
  return (
    <div className="relative min-h-screen overflow-x-hidden bg-[#050816] text-white">
      <AnimatedBackground />

      <Navbar />

      <main className="relative z-10">
        <Outlet />
      </main>
    </div>
  );
}