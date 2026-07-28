import fs from 'node:fs';
import path from 'node:path';
import process from 'node:process';
import { fileURLToPath } from 'node:url';

const repoRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const backendRoot = path.join(repoRoot, 'backend');
const format = process.argv.includes('--json') ? 'json' : 'text';

function walk(dir) {
  return fs.readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const file = path.join(dir, entry.name);
    return entry.isDirectory() ? walk(file) : [file];
  });
}

function quotedValues(source) {
  return [...source.matchAll(/["']([^"']*)["']/g)].map((match) => match[1]);
}

function securityFor(source, mappingIndex, classDeclarationIndex) {
  const nextFunction = source.slice(mappingIndex).search(/\b(?:fun|public|protected|private)\s+[A-Za-z_]/);
  const end = nextFunction < 0 ? source.length : mappingIndex + nextFunction;
  const methodHead = source.slice(mappingIndex, end);
  const classHead = source.slice(0, classDeclarationIndex < 0 ? 0 : classDeclarationIndex);
  return /@PermitAll\b/.test(methodHead) || /@PermitAll\b/.test(classHead)
    ? 'permit-all'
    : 'authenticated';
}

const routes = [];
for (const file of walk(backendRoot).filter((candidate) =>
  /\.(kt|java)$/.test(candidate) && candidate.includes(`${path.sep}controller${path.sep}app${path.sep}`))) {
  const source = fs.readFileSync(file, 'utf8');
  const classMapping = source.match(/@RequestMapping\s*\(([^)]*)\)/s);
  const classPaths = classMapping ? quotedValues(classMapping[1]) : [''];
  const classDeclarationIndex = source.search(/\b(?:open\s+)?class\s+[A-Za-z_]/);
  const mappingRegex = /@(Get|Post|Put|Delete|Patch|Request)Mapping\s*(?:\(([^)]*)\))?/gs;
  let mapping;
  while ((mapping = mappingRegex.exec(source)) !== null) {
    if (classMapping && mapping.index === classMapping.index) continue;
    const method = mapping[1].toUpperCase();
    const methodPaths = quotedValues(mapping[2] ?? '');
    for (const base of classPaths) {
      for (const methodPath of methodPaths.length ? methodPaths : ['']) {
        const route = `/app-api/${base}/${methodPath}`.replace(/\/+/g, '/').replace(/\/$/, '');
        routes.push({
          method,
          path: route,
          access: securityFor(source, mapping.index, classDeclarationIndex),
          file: path.relative(repoRoot, file).replaceAll(path.sep, '/'),
        });
      }
    }
  }
}

routes.sort((left, right) => `${left.path} ${left.method}`.localeCompare(`${right.path} ${right.method}`));
const uniqueRoutes = [...new Map(routes.map((route) => [`${route.method} ${route.path}`, route])).values()];

if (format === 'json') {
  process.stdout.write(`${JSON.stringify(uniqueRoutes, null, 2)}\n`);
} else {
  for (const route of uniqueRoutes) {
    process.stdout.write(`${route.method.padEnd(6)} ${route.path.padEnd(70)} ${route.access.padEnd(14)} ${route.file}\n`);
  }
  process.stderr.write(`count=${uniqueRoutes.length}\n`);
}
