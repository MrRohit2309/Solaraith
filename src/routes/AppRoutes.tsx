import { Routes, Route } from "react-router-dom";
import MainLayout from "../layouts/MainLayout";

import Landing from "../pages/Landing";
import Dashboard from "../pages/Dashboard";
import About from "../pages/About";
import Features from "../pages/Features";
import Pricing from "../pages/Pricing";
import NotFound from "../pages/NotFound";

export default function AppRoutes() {
  return (
    <Routes>
      <Route element={<MainLayout />}>
        <Route path="/" element={<Landing />} />
        <Route path="/dashboard" element={<Dashboard />} />
        <Route path="/about" element={<About />} />
        <Route path="/features" element={<Features />} />
        <Route path="/pricing" element={<Pricing />} />
        <Route path="*" element={<NotFound />} />
      </Route>
    </Routes>
  );
}