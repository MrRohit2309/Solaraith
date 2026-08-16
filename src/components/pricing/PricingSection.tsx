import { motion } from "framer-motion";
import { Check, Sparkles, Zap } from "lucide-react";
import { Link } from "react-router-dom";

const plans = [
  {
    name: "Starter",
    description: "For experimenting with AI-powered development.",
    price: "Free",
    features: [
      "5 AI projects",
      "Core AI agents",
      "Basic code generation",
      "Community support",
    ],
    button: "Start Free",
    popular: false,
  },
  {
    name: "Pro",
    description: "For developers building serious applications.",
    price: "$29",
    features: [
      "Unlimited projects",
      "Full AI engineering team",
      "Advanced code generation",
      "Automated testing",
      "Security analysis",
      "Deployment workflows",
    ],
    button: "Start Building",
    popular: true,
  },
  {
    name: "Enterprise",
    description: "For teams shipping software at scale.",
    price: "Custom",
    features: [
      "Everything in Pro",
      "Dedicated AI agents",
      "Team collaboration",
      "Private deployments",
      "Advanced security",
      "Priority support",
    ],
    button: "Contact Sales",
    popular: false,
  },
];

export default function PricingSection() {
  return (
    <section className="relative overflow-hidden py-28 sm:py-36">
      {/* Background */}
      <div className="pointer-events-none absolute left-1/2 top-1/2 h-[600px] w-[600px] -translate-x-1/2 -translate-y-1/2 rounded-full bg-purple-500/[0.05] blur-[150px]" />

      <div className="relative mx-auto max-w-7xl px-6 lg:px-8">
        {/* Heading */}
        <motion.div
          initial={{ opacity: 0, y: 25 }}
          whileInView={{ opacity: 1, y: 0 }}
          viewport={{ once: true, amount: 0.25 }}
          transition={{ duration: 0.7 }}
          className="mx-auto mb-16 max-w-3xl text-center"
        >
          <div className="mb-5 inline-flex items-center gap-2 rounded-full border border-purple-400/20 bg-purple-400/[0.06] px-3 py-1.5 text-xs font-medium uppercase tracking-[0.18em] text-purple-300">
            <Sparkles className="h-3 w-3" />
            Simple Pricing
          </div>

          <h2 className="text-3xl font-semibold tracking-tight text-white sm:text-4xl lg:text-5xl">
            Choose the way you
            <br />
            <span className="bg-gradient-to-r from-indigo-400 via-purple-400 to-cyan-300 bg-clip-text text-transparent">
              build software.
            </span>
          </h2>

          <p className="mt-5 text-base leading-7 text-white/45 sm:text-lg">
            Start experimenting for free and scale when your projects demand
            more AI engineering power.
          </p>
        </motion.div>

        {/* Pricing Grid */}
        <div className="grid gap-5 lg:grid-cols-3">
          {plans.map((plan, index) => (
            <motion.article
              key={plan.name}
              initial={{ opacity: 0, y: 30 }}
              whileInView={{ opacity: 1, y: 0 }}
              viewport={{ once: true, amount: 0.15 }}
              transition={{
                duration: 0.6,
                delay: index * 0.1,
              }}
              whileHover={{ y: -6 }}
              className={`relative overflow-hidden rounded-3xl border p-7 backdrop-blur-xl transition-colors duration-300 sm:p-8 ${
                plan.popular
                  ? "border-indigo-400/30 bg-indigo-500/[0.07] shadow-[0_25px_80px_rgba(99,102,241,0.12)]"
                  : "border-white/10 bg-white/[0.035] hover:border-white/20"
              }`}
            >
              {/* Popular Badge */}
              {plan.popular && (
                <div className="absolute right-5 top-5 inline-flex items-center gap-1.5 rounded-full border border-indigo-400/20 bg-indigo-400/10 px-3 py-1 text-[10px] font-semibold uppercase tracking-wider text-indigo-300">
                  <Zap className="h-3 w-3" />
                  Most Popular
                </div>
              )}

              {/* Glow */}
              {plan.popular && (
                <div className="pointer-events-none absolute -right-20 -top-20 h-48 w-48 rounded-full bg-indigo-500/10 blur-3xl" />
              )}

              <div className="relative z-10">
                <h3 className="text-xl font-semibold text-white">
                  {plan.name}
                </h3>

                <p className="mt-2 min-h-[48px] text-sm leading-6 text-white/40">
                  {plan.description}
                </p>

                {/* Price */}
                <div className="mt-8 flex items-end gap-2">
                  <span className="text-4xl font-semibold tracking-tight text-white">
                    {plan.price}
                  </span>

                  {plan.price === "$29" && (
                    <span className="pb-1 text-sm text-white/30">
                      / month
                    </span>
                  )}
                </div>

                {/* Button */}
                <Link
                  to="/dashboard"
                  className={`mt-8 flex w-full items-center justify-center rounded-xl px-5 py-3 text-sm font-semibold transition-all duration-300 ${
                    plan.popular
                      ? "bg-gradient-to-r from-indigo-500 via-purple-500 to-blue-500 text-white shadow-[0_0_30px_rgba(99,102,241,0.2)] hover:-translate-y-0.5 hover:shadow-[0_0_40px_rgba(99,102,241,0.35)]"
                      : "border border-white/10 bg-white/[0.05] text-white/70 hover:border-white/20 hover:bg-white/[0.08] hover:text-white"
                  }`}
                >
                  {plan.button}
                </Link>

                {/* Features */}
                <div className="mt-8 border-t border-white/10 pt-7">
                  <p className="mb-4 text-xs font-medium uppercase tracking-[0.15em] text-white/25">
                    Includes
                  </p>

                  <ul className="space-y-3">
                    {plan.features.map((feature) => (
                      <li
                        key={feature}
                        className="flex items-center gap-3 text-sm text-white/50"
                      >
                        <span className="flex h-5 w-5 shrink-0 items-center justify-center rounded-full bg-emerald-400/10">
                          <Check className="h-3 w-3 text-emerald-300" />
                        </span>

                        {feature}
                      </li>
                    ))}
                  </ul>
                </div>
              </div>
            </motion.article>
          ))}
        </div>

        {/* Bottom Note */}
        <motion.p
          initial={{ opacity: 0 }}
          whileInView={{ opacity: 1 }}
          viewport={{ once: true }}
          transition={{ delay: 0.3 }}
          className="mt-8 text-center text-xs text-white/25"
        >
          No credit card required to start. Upgrade whenever you need more
          engineering capacity.
        </motion.p>
      </div>
    </section>
  );
}