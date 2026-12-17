// Trusted compiler pass. Parse the TSX as data. Never load the generated module.
const fs = require('node:fs');
const ts = require('typescript');
const normalize = process.argv[2] === '--normalize';
const input = fs.readFileSync(normalize ? 'response.tsx' : 'src/App.tsx', 'utf8');
const file = ts.createSourceFile('App.tsx', input, ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
function reject(code) {
  console.error(code);
  process.exit(1);
}
function normalizeModule() {
  const statements = [...file.statements];
  const moduleForm = statements.some(node => ts.isImportDeclaration(node) || ts.isExportAssignment(node) ||
    ts.isExportDeclaration(node) || (ts.isFunctionDeclaration(node) && node.modifiers?.some(mod =>
      mod.kind === ts.SyntaxKind.ExportKeyword)));
  if (!moduleForm) return null;
  if (file.parseDiagnostics.length) reject('MODULE_STRUCTURE');
  if (file.referencedFiles.length || file.typeReferenceDirectives.length || file.libReferenceDirectives.length ||
      file.amdDependencies.length || file.moduleName || file.pragmas.size) reject('DEPENDENCY_IMPORT_OR_REFERENCE');

  const hooks = new Set();
  const allowed = new Set(JSON.parse(fs.readFileSync('hooks.json', 'utf8')));
  let defaultReact = false;
  while (statements.length && ts.isImportDeclaration(statements[0])) {
    const {moduleSpecifier, importClause, attributes} = statements.shift();
    if (!ts.isStringLiteral(moduleSpecifier) || moduleSpecifier.text !== 'react' || !importClause ||
        importClause.isTypeOnly || attributes) reject('DEPENDENCY_MODULE');
    if (importClause.name) {
      if (importClause.name.text !== 'React' || defaultReact) reject('DEPENDENCY_MODULE');
      defaultReact = true;
    }
    const named = importClause.namedBindings;
    if (named) {
      if (!ts.isNamedImports(named) || !named.elements.length) reject('DEPENDENCY_MODULE');
      for (const binding of named.elements) {
        if (binding.isTypeOnly || binding.propertyName || !allowed.has(binding.name.text) || hooks.has(binding.name.text))
          reject('DEPENDENCY_MODULE');
        hooks.add(binding.name.text);
      }
    }
  }
  const [declaration, exported] = statements;
  const isDefaultAssignment = node => node && ts.isExportAssignment(node) && !node.isExportEquals;
  let component, binding;
  if (statements.length === 1 && ts.isFunctionDeclaration(declaration) &&
      declaration.modifiers?.length === 2 && declaration.modifiers[0].kind === ts.SyntaxKind.ExportKeyword &&
      declaration.modifiers[1].kind === ts.SyntaxKind.DefaultKeyword) {
    component = declaration;
  } else if (statements.length === 1 && isDefaultAssignment(declaration)) {
    component = unparenthesize(declaration.expression);
  } else if (statements.length === 2 && isDefaultAssignment(exported) && ts.isIdentifier(exported.expression) &&
      !declaration.modifiers?.length) {
    binding = exported.expression.text;
    if (ts.isFunctionDeclaration(declaration) && declaration.name?.text === binding) {
      component = declaration;
    } else if (ts.isVariableStatement(declaration) && declaration.declarationList.flags & ts.NodeFlags.Const &&
        declaration.declarationList.declarations.length === 1) {
      const variable = declaration.declarationList.declarations[0];
      if (ts.isIdentifier(variable.name) && variable.name.text === binding && !variable.type && variable.initializer)
        component = unparenthesize(variable.initializer);
    }
  }
  if (!component || (!ts.isFunctionDeclaration(component) && !ts.isArrowFunction(component) &&
      !ts.isFunctionExpression(component)) || !component.body || component.parameters.length ||
      component.typeParameters?.length || component.asteriskToken ||
      component.modifiers?.some(mod => mod.kind === ts.SyntaxKind.AsyncKeyword)) reject('MODULE_STRUCTURE');
  // Moving the body into the trusted App would change the meaning of these bindings.
  const movedBindings = new Set(['App', 'arguments', binding, component.name?.text]);
  function checkBindings(node) {
    if ((ts.isIdentifier(node) && movedBindings.has(node.text)) ||
        node.kind === ts.SyntaxKind.ThisKeyword || node.kind === ts.SyntaxKind.SuperKeyword ||
        ts.isMetaProperty(node)) reject('MODULE_BINDING');
    ts.forEachChild(node,checkBindings);
  }
  checkBindings(component.body);
  const body = ts.isBlock(component.body) ? input.slice(component.body.getStart(file)+1,component.body.end-1)
    : 'return (\n'+component.body.getText(file)+'\n);';
  return {hooks:[...hooks], defaultReact, body};
}
if (normalize) {
  fs.writeFileSync('normalized.json', JSON.stringify(normalizeModule()));
  process.exit(0);
}

if (file.parseDiagnostics.length) reject('TYPESCRIPT');
const acceptance = JSON.parse(fs.readFileSync('acceptance.json', 'utf8'));
const brief = Array.isArray(acceptance) ? acceptance.join('\n') : acceptance.criteria;
const [imports, app] = file.statements;
if (file.statements.length !== 2 || !ts.isImportDeclaration(imports) ||
    imports.moduleSpecifier.text !== 'react' || !ts.isFunctionDeclaration(app) ||
    app.name?.text !== 'App' || !app.body || app.end !== input.trimEnd().length) reject('BOUNDARY');
const hooks = new Set(imports.importClause.namedBindings?.elements.map(e => e.name.text) ?? []);
const allowedHooks = new Set(JSON.parse(fs.readFileSync('hooks.json', 'utf8')));
const used = new Set(), calls = new Set(), attrs = new Set(), controls = new Set();
function unparenthesize(expression) {
  while (ts.isParenthesizedExpression(expression)) expression = expression.expression;
  return expression;
}
const forbidden = new Set(['globalThis','window','document','location','navigator','self','parent','top',
  'postMessage','Function','eval','constructor','__proto__','prototype','fetch','WebSocket',
  'XMLHttpRequest','Worker','SharedWorker','EventSource','sendBeacon','importScripts','require',
  'dangerouslySetInnerHTML','innerHTML','outerHTML','createElement','Reflect','Proxy','setTimeout','setInterval','indexedDB','sessionStorage','clear','URL','BroadcastChannel','WorkerGlobalScope','WebTransport','RTCPeerConnection']);
let state = false, primary = false, primaryControl = false, primaryHandler = false;
let hasReturn = false, hasValue = false;
function attribute(tag, name) {
  return tag.attributes.properties.find(attr => ts.isJsxAttribute(attr) && attr.name.getText(file) === name)?.initializer;
}
function literal(value) {
  const expression = value && ts.isJsxExpression(value) ? value.expression : value;
  if (expression && ts.isStringLiteralLike(expression)) return expression.text;
}
function hasHandler(value) {
  return value && ts.isJsxExpression(value) && value.expression &&
    (ts.isIdentifier(value.expression) || ts.isPropertyAccessExpression(value.expression) ||
      ts.isArrowFunction(value.expression) || ts.isFunctionExpression(value.expression));
}
function hasSubmitHandler(node) {
  for (let ancestor = node.parent; ancestor && !ts.isFunctionLike(ancestor); ancestor = ancestor.parent) {
    if (ts.isJsxElement(ancestor) && ancestor.openingElement.tagName.getText(file) === 'form')
      return hasHandler(attribute(ancestor.openingElement,'onSubmit'));
  }
  return false;
}
function inspect(node) {
  if (ts.isImportDeclaration(node) || ts.isExportDeclaration(node) || ts.isModuleDeclaration(node) ||
      ts.isExportAssignment(node) || ts.isImportEqualsDeclaration(node) ||
      (ts.canHaveModifiers(node) && ts.getModifiers(node)?.some(modifier =>
        modifier.kind === ts.SyntaxKind.ExportKeyword || modifier.kind === ts.SyntaxKind.DefaultKeyword)))
    reject('DEPENDENCY_MODULE');
  if (ts.isImportTypeNode(node) || node.kind === ts.SyntaxKind.ImportKeyword ||
      (ts.isIdentifier(node) && node.text === 'require')) reject('DEPENDENCY_DYNAMIC_MODULE');
  if (ts.isJsxSpreadAttribute(node)) reject('DEPENDENCY_JSX_ATTRIBUTE');
  if (node.kind === ts.SyntaxKind.ThisKeyword || (ts.isIdentifier(node) && forbidden.has(node.text)))
    reject('DEPENDENCY_BROWSER_API');
  if (ts.isElementAccessExpression(node) && ts.isStringLiteralLike(node.argumentExpression) &&
      forbidden.has(node.argumentExpression.text)) reject(node.argumentExpression.text === 'require'
        ? 'DEPENDENCY_DYNAMIC_MODULE' : 'DEPENDENCY_BROWSER_API');
  if (ts.isExpressionStatement(node)) {
    const value = unparenthesize(node.expression);
    if (ts.isJsxElement(value) || ts.isJsxSelfClosingElement(value) || ts.isJsxFragment(value))
      reject('BARE_JSX');
  }
  if (ts.isReturnStatement(node)) {
    let scope = node.parent;
    while (scope && !ts.isFunctionLike(scope)) scope = scope.parent;
    if (scope === app) {
      hasReturn = true;
      if (!node.expression) reject('RETURN_EMPTY');
      if (unparenthesize(node.expression).kind !== ts.SyntaxKind.NullKeyword) hasValue = true;
    }
  }
  if (ts.isThrowStatement(node)) {
    const value = unparenthesize(node.expression);
    const message = ts.isNewExpression(value) && ts.isIdentifier(value.expression) &&
      value.expression.text === 'Error' ? value.arguments?.[0] : value;
    if (message && ts.isStringLiteralLike(message) && /\b(?:not implemented|todo|fixme|implement me|your code here)\b/i.test(message.text))
      reject('PLACEHOLDER');
  }
  if (ts.isCallExpression(node)) {
    const fn = node.expression;
    if (ts.isIdentifier(fn) && fn.text === 'open') reject('DEPENDENCY_BROWSER_API');
    if (ts.isPropertyAccessExpression(fn)) calls.add(fn.name.text);
    const namedHook = ts.isIdentifier(fn) && /^use[A-Z]/.test(fn.text);
    const qualifiedHook = ts.isPropertyAccessExpression(fn) && ts.isIdentifier(fn.expression) &&
      fn.expression.text === 'React' && /^use[A-Z]/.test(fn.name.text);
    if (namedHook || qualifiedHook) {
      const hook = namedHook ? fn.text : fn.name.text;
      if (!(namedHook ? hooks.has(hook) : imports.importClause.name?.text === 'React' && allowedHooks.has(hook)) ||
          (!ts.isVariableDeclaration(node.parent) && !ts.isExpressionStatement(node.parent)))
        reject('HOOKS');
      const statement = ts.isVariableDeclaration(node.parent) ? node.parent.parent.parent : node.parent;
      if (statement.parent !== app.body) reject('HOOKS');
      if (namedHook) used.add(hook);
      if (['useState','useReducer'].includes(hook)) state = true;
    }
  }
  if (ts.isJsxOpeningElement(node) || ts.isJsxSelfClosingElement(node)) {
    const tag = node.tagName.getText(file);
    if (/^(html|head|body|script|style|link|base|meta|iframe|object|embed|svg|math)$/i.test(tag)) reject('HTML');
    controls.add(tag);
    if (literal(attribute(node,'data-testid')) === 'primary-action') {
      primary = true;
      const type = attribute(node,'type');
      const submit = tag === 'button' && (!type || literal(type) === 'submit') ||
        tag === 'input' && literal(type) === 'submit';
      if (tag === 'button' || submit) {
        primaryControl = true;
        primaryHandler ||= Boolean(hasHandler(attribute(node,'onClick')) || (submit && hasSubmitHandler(node)));
      }
    }
  }
  if (ts.isJsxAttribute(node)) {
    const name = node.name.getText(file);
    if (/^(src|srcSet|href|action|formAction|srcDoc|ref|dangerouslySetInnerHTML)$/i.test(name)) reject('DEPENDENCY_JSX_ATTRIBUTE');
    attrs.add(name);
  }
  ts.forEachChild(node,inspect);
}
inspect(app.body);
if (!hasReturn) reject('RETURN_MISSING');
if (!hasValue) reject('RETURN_NULL_ONLY');
if (!state || used.size !== hooks.size) reject('HOOKS');
if (!primary) reject('PRIMARY_ACTION_MISSING');
if (!primaryControl) reject('PRIMARY_CONTROL_MISSING');
if (!primaryHandler) reject('PRIMARY_HANDLER_MISSING');
// Necessary evidence only. Human review still checks semantics against the approved brief.
if (/\b(localStorage|browser storage|persist(?:ence|ent)?)\b/i.test(brief) &&
    (!calls.has('getItem') || !calls.has('setItem') || !/\blocalStorage\b/.test(input))) reject('PERSISTENCE');
if ((/\b(create|add|crud) (?:a |an )?(task|product|item|record|book|contact|expense)s?\b/i.test(brief) &&
      !controls.has('input') && !controls.has('textarea')) ||
    (/\bsort(?:ing|able)?\b/i.test(brief) && !calls.has('sort') && !calls.has('toSorted')) ||
    (/\bfilter(?:ing|s)?\b/i.test(brief) && !calls.has('filter')) ||
    (/\b(crud|delete)\b/i.test(brief) && !/\b(delete|remove)\b/i.test(input)) ||
    (/\b(crud|edit)\b/i.test(brief) && !/\b(edit|update)\b/i.test(input)) ||
    (/\b(crud|required fields?)\b/i.test(brief) && !attrs.has('required') && !calls.has('trim')) ||
    (/\b(total|sum) (price|amount|quantity|expenses)\b/i.test(brief) && !calls.has('reduce'))) reject('COVERAGE');
