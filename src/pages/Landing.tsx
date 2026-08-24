import { useEffect } from "react";

import Hero from "../components/hero/Hero";
import Agents from "../components/agents/Agents";
import Workflow from "../components/workflow/Workflow";
import AgentCommandCenter from "../components/agents/AgentCommandCenter";
import Features from "../components/features/Features";
import ProjectBuilder from "../components/features/ProjectBuilder";
import PricingSection from "../components/pricing/PricingSection";
import FinalCTA from "../components/cta/FinalCTA";
import Footer from "../components/footer/Footer";

export default function Landing() {
  useEffect(() => {
    const hash = window.location.hash;

    if (!hash) return;

    const id = hash.substring(1);

    // Wait for all landing-page sections to mount.
    const timer = window.setTimeout(() => {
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
    }, 50);

    return () => {
      window.clearTimeout(timer);
    };
  }, []);

  return (
    <main>
      <Hero />

      <Agents />

      <Workflow />

      <AgentCommandCenter />

      <Features />

      <ProjectBuilder />

      <PricingSection />

      <FinalCTA />

      <Footer />
    </main>
  );
}