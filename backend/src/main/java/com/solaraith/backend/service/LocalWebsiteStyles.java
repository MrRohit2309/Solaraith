package com.solaraith.backend.service;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Local styles for semantic markup, conventional component classes, and common utility classes. */
final class LocalWebsiteStyles {
    private static final Pattern TOKEN = Pattern.compile("[a-zA-Z][a-zA-Z0-9:./-]{0,60}");
    private static final Pattern SPACING = Pattern.compile("(p[xytrbl]?|m[xytrbl]?|gap)-(\\d{1,2}(?:\\.5)?)");
    private static final Map<String, String> SPACING_PROPERTIES = Map.ofEntries(
            Map.entry("p", "padding"), Map.entry("px", "padding-inline"), Map.entry("py", "padding-block"),
            Map.entry("pt", "padding-block-start"), Map.entry("pb", "padding-block-end"),
            Map.entry("pl", "padding-inline-start"), Map.entry("pr", "padding-inline-end"),
            Map.entry("m", "margin"), Map.entry("mx", "margin-inline"), Map.entry("my", "margin-block"),
            Map.entry("mt", "margin-block-start"), Map.entry("mb", "margin-block-end"),
            Map.entry("ml", "margin-inline-start"), Map.entry("mr", "margin-inline-end"), Map.entry("gap", "gap"));
    private static final Map<String, String> UTILITIES = Map.ofEntries(
            Map.entry("flex", "display:flex"), Map.entry("flex-1", "flex:1;min-width:0"),
            Map.entry("flex-col", "flex-direction:column"), Map.entry("flex-row", "flex-direction:row"),
            Map.entry("grid", "display:grid"), Map.entry("grid-cols-1", "grid-template-columns:minmax(0,1fr)"),
            Map.entry("grid-cols-2", "grid-template-columns:repeat(2,minmax(0,1fr))"),
            Map.entry("grid-cols-3", "grid-template-columns:repeat(3,minmax(0,1fr))"),
            Map.entry("items-center", "align-items:center"), Map.entry("justify-center", "justify-content:center"),
            Map.entry("justify-between", "justify-content:space-between"), Map.entry("self-start", "align-self:flex-start"),
            Map.entry("self-center", "align-self:center"), Map.entry("mx-auto", "margin-inline:auto"),
            Map.entry("mt-auto", "margin-top:auto"), Map.entry("w-full", "width:100%"),
            Map.entry("max-w-xl", "max-width:36rem"), Map.entry("max-w-lg", "max-width:32rem"),
            Map.entry("max-w-2xl", "max-width:42rem"), Map.entry("max-w-4xl", "max-width:56rem"),
            Map.entry("max-w-7xl", "max-width:80rem"), Map.entry("min-h-screen", "min-height:100vh"),
            Map.entry("sticky", "position:sticky"), Map.entry("fixed", "position:fixed"),
            Map.entry("relative", "position:relative"), Map.entry("absolute", "position:absolute"),
            Map.entry("inset-0", "inset:0"), Map.entry("top-0", "top:0"),
            Map.entry("right-6", "right:1rem"), Map.entry("top-6", "top:1rem"),
            Map.entry("col-span-2", "grid-column:span 2"), Map.entry("w-8", "width:2rem"),
            Map.entry("w-9", "width:2.25rem"), Map.entry("h-8", "height:2rem"), Map.entry("h-9", "height:2.25rem"),
            Map.entry("z-50", "z-index:50"), Map.entry("z-40", "z-index:40"),
            Map.entry("overflow-x-auto", "overflow-x:auto"), Map.entry("overflow-y-auto", "overflow-y:auto"),
            Map.entry("overflow-hidden", "overflow:hidden"), Map.entry("whitespace-nowrap", "white-space:nowrap"),
            Map.entry("text-center", "text-align:center"), Map.entry("text-xs", "font-size:.8rem"),
            Map.entry("text-sm", "font-size:.9rem"), Map.entry("text-lg", "font-size:1.125rem"),
            Map.entry("text-xl", "font-size:1.3rem"), Map.entry("text-2xl", "font-size:1.55rem"),
            Map.entry("text-3xl", "font-size:1.9rem"), Map.entry("text-4xl", "font-size:2.5rem"),
            Map.entry("text-6xl", "font-size:3.8rem"), Map.entry("font-bold", "font-weight:700"),
            Map.entry("font-extrabold", "font-weight:800"), Map.entry("font-black", "font-weight:900"),
            Map.entry("font-semibold", "font-weight:650"), Map.entry("uppercase", "text-transform:uppercase"),
            Map.entry("rounded-full", "border-radius:99rem"), Map.entry("rounded-lg", "border-radius:.65rem"),
            Map.entry("rounded-xl", "border-radius:.85rem"), Map.entry("rounded-2xl", "border-radius:1rem"),
            Map.entry("rounded-3xl", "border-radius:1.4rem"), Map.entry("cursor-pointer", "cursor:pointer"),
            Map.entry("inline-block", "display:inline-block"), Map.entry("block", "display:block"),
            Map.entry("space-y-4", "--space:1rem"), Map.entry("space-y-2", "--space:.5rem"));

    private LocalWebsiteStyles() {}

    static String render(String app, String requirements) {
        FrontendWebsite.checkApp(app);
        var classes = new TreeSet<>(FrontendWebsite.classes(app));
        boolean dark = requirements != null && Pattern.compile("(?i)\\bdark\\b").matcher(requirements).find()
                || classes.contains("bg-slate-950");
        var css = new StringBuilder(dark ? DARK : LIGHT).append(BASE);
        // An actual literal class anchors compatibility even when a project uses custom names.
        css.append('.').append(classes.first()).append("{min-inline-size:0}\n");
        utilityTokens(app).stream().sorted(java.util.Comparator.comparingInt(LocalWebsiteStyles::cascadeOrder))
                .forEach(token -> appendUtility(css, token));
        return css.append(ROLES).toString();
    }

    private static Set<String> utilityTokens(String app) {
        var tokens = new TreeSet<String>();
        // Only known tokens are emitted. Quoted values also cover conditional and template branches.
        Pattern.compile("(['\"`])([^'\"`]*)\\1").matcher(app).results()
                .flatMap(match -> java.util.Arrays.stream(match.group(2).split("\\s+")))
                .filter(token -> TOKEN.matcher(token).matches()).forEach(tokens::add);
        return tokens;
    }

    private static int cascadeOrder(String token) {
        if (token.startsWith("sm:")) return 1;
        if (token.startsWith("md:")) return 2;
        if (token.startsWith("lg:")) return 3;
        return 0;
    }

    private static void appendUtility(StringBuilder css, String token) {
        String[] parts = token.split(":", 2);
        String variant = parts.length == 2 ? parts[0] : "";
        String utility = parts[parts.length - 1];
        String declaration = UTILITIES.get(utility);
        if (declaration == null) {
            var spacing = SPACING.matcher(utility);
            if (spacing.matches()) {
                declaration = SPACING_PROPERTIES.get(spacing.group(1)) + ":" + Double.parseDouble(spacing.group(2)) / 4 + "rem";
            }
        }
        if (declaration == null) declaration = colors(utility);
        if (declaration == null) return;
        String query = switch (variant) {
            case "sm" -> "36rem";
            case "md" -> "48rem";
            case "lg" -> "64rem";
            default -> null;
        };
        if (query == null && !variant.isEmpty() && !variant.equals("hover")) return;
        if (query != null) css.append("@media(min-width:").append(query).append("){");
        css.append("[class~=\"").append(token).append("\"]");
        if (variant.equals("hover")) css.append(":hover");
        css.append('{').append(declaration).append('}');
        if (query != null) css.append('}');
        css.append('\n');
    }

    private static String colors(String utility) {
        if (utility.startsWith("text-slate-")) return "color:var(--muted)";
        if (utility.startsWith("text-indigo-")) return "color:var(--accent-text)";
        if (utility.startsWith("text-rose-")) return "color:var(--error)";
        if (utility.startsWith("text-emerald-")) return "color:var(--success)";
        if (utility.startsWith("border-indigo-")) return "border:1px solid var(--accent)";
        if (utility.startsWith("border-slate-")) return "border:1px solid var(--border)";
        if (utility.startsWith("bg-slate-9")) return "background-color:var(--panel)";
        if (utility.matches("bg-indigo-\\d{3}/\\d{1,2}")) return "background-color:var(--tint)";
        if (utility.startsWith("bg-indigo-")) return "background:var(--gradient);color:#fff";
        if (utility.startsWith("bg-rose-")) return "background-color:var(--error-bg)";
        if (utility.startsWith("bg-emerald-")) return "background-color:var(--success-bg)";
        return null;
    }

    private static final String DARK = """
            :root{color-scheme:dark;--page:#0b1020;--panel:#151d31;--line:#1c2943;--ink:#f1f5ff;
            --muted:#bac8e0;--border:#334463;--accent:#8795ff;--accent-text:#b9c4ff;--tint:#293259;
            --gradient:linear-gradient(115deg,#5141ca,#6e46c4);--error:#ffc6d3;--error-bg:#482435;
            --success:#a9efd5;--success-bg:#213e36;--shadow:0 10px 34px #03071265}
            """;
    private static final String LIGHT = """
            :root{color-scheme:light;--page:#f4f7ff;--panel:#fff;--line:#edf1ff;--ink:#172342;
            --muted:#455779;--border:#c5cfee;--accent:#5141bd;--accent-text:#42368e;--tint:#e4e8ff;
            --gradient:linear-gradient(115deg,#5141ca,#6e46c4);--error:#8b2546;--error-bg:#ffe6ec;
            --success:#115943;--success-bg:#e0f7eb;--shadow:0 10px 34px #24397422}
            """;
    private static final String BASE = """
            *,*::before,*::after{box-sizing:border-box}
            body{margin:0;background:var(--page);color:var(--ink);font:1rem/1.55 system-ui,sans-serif}
            h1,h2,h3,p{margin:0} h1,h2,h3{line-height:1.16;overflow-wrap:anywhere}
            header{background:var(--panel);border-bottom:1px solid var(--border);z-index:3}
            nav{display:flex;flex-wrap:wrap;gap:.4rem;align-items:center}
            main,section,article,form{min-width:0} main{width:100%}
            button,input,select,textarea{font:inherit;max-width:100%}
            button{background:var(--line);color:var(--ink);border:1px solid var(--border);border-radius:.75rem;
            padding:.55rem .9rem;cursor:pointer;transition:background-color .16s,border-color .16s,transform .16s}
            button:hover{border-color:var(--accent);transform:translateY(-1px)}
            button[aria-pressed="true"],button[aria-selected="true"],[class~="active"]{background:var(--tint);color:var(--accent-text)}
            button:disabled{cursor:default;opacity:.65;transform:none}
            a{color:var(--accent-text)}
            :where(button,a,input,select,textarea,[tabindex]):focus-visible{outline:3px solid var(--accent);outline-offset:3px}
            input,select,textarea{color:var(--ink);background:var(--page);border:1px solid var(--border);
            border-radius:.75rem;padding:.65rem .8rem;min-width:0}
            input::placeholder,textarea::placeholder{color:var(--muted);opacity:.8}
            form{display:grid;gap:.85rem} label{display:block;font-weight:600}
            footer{padding:1.4rem;color:var(--muted);text-align:center;border-top:1px solid var(--border)}
            """;
    private static final String ROLES = """
            :where([class*="hero"],section[class~="overflow-hidden"]){background:radial-gradient(ellipse at 80% 5%,var(--tint),transparent 60%),var(--panel);
            border-bottom:1px solid var(--border);padding:clamp(2.5rem,8vw,5rem) 1rem}
            :where([class*="hero"],section[class~="overflow-hidden"]) h1{font-size:clamp(2.05rem,7vw,4rem);letter-spacing:-.035em}
            :where(article,[class*="card"],.grid>.group){background:var(--panel);border:1px solid var(--border);
            border-radius:1rem;padding:1.1rem;box-shadow:var(--shadow);transition:border-color .17s,transform .17s}
            :where([class*="card"],.grid>.group):hover{border-color:var(--accent);transform:translateY(-2px)}
            :where([class*="badge"],span[class~="rounded-full"]){background:var(--tint);color:var(--accent-text);
            border-radius:99rem;padding:.2rem .55rem;font-weight:650}
            :where([class*="cards"],[class*="card-grid"]){display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,16rem),1fr));gap:1rem}
            .grid>.group{min-width:0}
            :where(dialog,[role="dialog"],[class*="modal-content"],.fixed.inset-0>.relative){background:var(--panel);
            color:var(--ink);border:1px solid var(--border);border-radius:1.25rem;box-shadow:var(--shadow);
            max-width:min(100%,36rem);max-height:calc(100dvh - 2rem);overflow:auto}
            :where(dialog,[role="dialog"],[class*="modal-content"]){padding:1.25rem}
            :where(dialog::backdrop,[class*="modal-overlay"],.fixed.inset-0){background:#080c19d9}
            .fixed.inset-0{padding:1rem;z-index:50;background:#080c19d9;backdrop-filter:blur(5px)}
            [class*="space-y-"]>*+*{margin-block-start:var(--space,.75rem)}
            header>div{min-height:4.25rem;gap:.65rem}
            @media(max-width:48rem){header>div{flex-wrap:wrap;padding-block:.6rem}
            .fixed.inset-0{align-items:flex-start}.fixed.inset-0>.relative{margin:auto}}
            @media(prefers-reduced-motion:reduce){*,*::before,*::after{transition:none!important;animation:none!important}}
            """;
}
