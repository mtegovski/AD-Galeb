// Writes backend/src/main/resources/timetable.json from src/app/data/trip-selector.data.ts, so the
// booking backend checks and prices trips from the same data as the website.
//
//   npm run export-timetable              writes the file
//   npm run export-timetable -- --check   fails if the file is out of date (prices changed, not exported)
import { build } from 'esbuild';
import { readFile, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const source = 'src/app/data/trip-selector.data.ts';
const target = 'backend/src/main/resources/timetable.json';
const check = process.argv.includes('--check');

// The data file is TypeScript: bundle it to JavaScript in memory and import that
const bundle = await build({
  entryPoints: [path.join(root, source)],
  bundle: true,
  format: 'esm',
  platform: 'neutral',
  write: false,
  logLevel: 'error',
});
const code = bundle.outputFiles[0].text;
const data = await import(`data:text/javascript;base64,${Buffer.from(code).toString('base64')}`);

const names = ({ mk, en, sr }) => ({ mk, en, sr });

const timetable = {
  generatedFrom: source,
  cities: Object.fromEntries(
    Object.entries(data.CITY_TRANSLATIONS).map(([id, cityNames]) => [id, names(cityNames)]),
  ),
  ohridBoarding: data.OHRID_BOARDING_POINT
    ? {
        lat: data.OHRID_BOARDING_POINT.lat,
        lng: data.OHRID_BOARDING_POINT.lng,
        label: data.OHRID_BOARDING_POINT.label ? names(data.OHRID_BOARDING_POINT.label) : null,
      }
    : null,
  routes: data.ROUTES.map(route => ({
    id: route.id,
    name: route.name,
    stops: route.stops.map(stop => ({
      cityId: stop.cityId,
      arrivalOffsetMin: stop.arrivalOffsetMin,
      departureOffsetMin: stop.departureOffsetMin,
    })),
    prices: route.prices,
  })),
  runs: data.RUNS.map(run => ({
    id: run.id,
    routeId: run.routeId,
    departureTimeLocal: run.departureTimeLocal,
  })),
};

const json = JSON.stringify(timetable, null, 2) + '\n';
const targetPath = path.join(root, target);

if (check) {
  const current = await readFile(targetPath, 'utf8').catch(() => '');
  if (current.replace(/\r\n/g, '\n') !== json) {
    console.error(`${target} is out of date: run "npm run export-timetable" and commit the result.`);
    process.exit(1);
  }
  console.log(`${target} is up to date.`);
} else {
  await writeFile(targetPath, json);
  console.log(
    `Wrote ${target}: ${timetable.routes.length} routes, ${timetable.runs.length} runs, ` +
      `${Object.keys(timetable.cities).length} cities.`,
  );
}
