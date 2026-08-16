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
  return (
    <main>
      <Hero />
      <Agents />
      <Workflow />
      <AgentCommandCenter />
      <Features />
      <ProjectBuilder/>
      <PricingSection/>
      <FinalCTA />
      <Footer />
    </main>
  );
}