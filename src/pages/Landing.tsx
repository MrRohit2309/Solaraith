import { useEffect } from "react";

import LandingExperience from "../components/landing/LandingExperience";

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

  return <LandingExperience />;
}