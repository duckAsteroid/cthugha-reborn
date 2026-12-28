import { useEffect, useMemo, useState } from 'react';
import { getReference } from '../api';
import type { ParamReference, ReferenceEntry, ReferenceStep, ReferenceTemplate } from '../types';

/** Formats a number for the reference table without long float tails. */
function num(v: number | undefined): string {
  if (v === undefined) return '';
  return Number.isInteger(v) ? String(v) : String(Number(v.toPrecision(6)));
}

function matches(entry: ReferenceEntry, query: string): boolean {
  if (!query) return true;
  const q = query.toLowerCase();
  return (
    entry.path.toLowerCase().includes(q) ||
    (entry.description ?? '').toLowerCase().includes(q) ||
    (entry.keys ?? []).some((k) => k.toLowerCase().includes(q))
  );
}

/** What can be set: the range and default, or the enum options by index. */
function Contract({ entry }: { entry: ReferenceEntry }) {
  if (entry.options) {
    return (
      <span>
        {entry.options.map((o, i) => (
          <span key={o} className={i === entry.default ? 'text-phosphor' : undefined}>
            {i > 0 && ', '}
            {i}={o}
          </span>
        ))}
      </span>
    );
  }
  if (entry.min === undefined) return null;
  return (
    <span>
      {num(entry.min)}–{num(entry.max)}
      <span className="text-neutral-500"> · default {num(entry.default)}</span>
      {entry.scale && <span className="text-neutral-500"> · {entry.scale}</span>}
    </span>
  );
}

function Flags({ entry }: { entry: ReferenceEntry }) {
  const flags: string[] = [];
  if (entry.animatable) flags.push('animatable');
  if (entry.persisted === false) flags.push('not saved');
  if (entry.controlled) flags.push('animated now');
  return <span className="text-neutral-500">{flags.join(' · ')}</span>;
}

function EntryTable({ entries, live }: { entries: ReferenceEntry[]; live: boolean }) {
  return (
    <table className="w-full text-xs border-collapse">
      <thead>
        <tr className="text-left text-neutral-500 font-mono uppercase tracking-wide">
          <th className="py-1.5 pr-3">Path</th>
          <th className="py-1.5 pr-3">Type</th>
          <th className="py-1.5 pr-3">Values</th>
          {live && <th className="py-1.5 pr-3">Now</th>}
          <th className="py-1.5 pr-3">Keys</th>
          <th className="py-1.5 pr-3">Description</th>
        </tr>
      </thead>
      <tbody>
        {entries.map((e) => (
          <tr key={e.path} className="border-t border-line align-top">
            <td className="py-1.5 pr-3 font-mono text-neutral-200 whitespace-nowrap">{e.path}</td>
            <td className="py-1.5 pr-3 font-mono text-neutral-400">{e.type}</td>
            <td className="py-1.5 pr-3 text-neutral-300">
              <Contract entry={e} /> <Flags entry={e} />
            </td>
            {live && (
              <td className="py-1.5 pr-3 font-mono text-neutral-300">
                {typeof e.value === 'number' ? num(e.value) : e.value}
              </td>
            )}
            <td className="py-1.5 pr-3 font-mono text-phosphor">{(e.keys ?? []).join(', ')}</td>
            <td className="py-1.5 pr-3 text-neutral-400">{e.description}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function Steps({ steps }: { steps: ReferenceStep[] }) {
  return (
    <ol className="list-decimal list-inside font-mono text-xs text-neutral-300 space-y-0.5">
      {steps.map((s, i) => (
        <li key={i}>
          {s.op === 'set' ? `set ${s.path} = ${s.value}` : `run ${s.path}`}
        </li>
      ))}
    </ol>
  );
}

function TemplateCard({ template, query }: { template: ReferenceTemplate; query: string }) {
  const options = template.options.filter(
    (o) =>
      !query ||
      o.label.toLowerCase().includes(query.toLowerCase()) ||
      (o.description ?? '').toLowerCase().includes(query.toLowerCase()) ||
      o.entries.some((e) => matches(e, query)),
  );
  if (options.length === 0) return null;
  return (
    <section className="border border-line rounded-md bg-panel p-4 space-y-3">
      <h3 className="font-mono font-bold text-phosphor">{template.title}</h3>
      {template.description && <p className="text-sm text-neutral-300">{template.description}</p>}
      <div className="grid gap-3 sm:grid-cols-3 text-xs">
        <div>
          <div className="text-neutral-500 font-mono uppercase mb-1">Lives under</div>
          <ul className="font-mono text-neutral-300 max-h-32 overflow-auto">
            {template.parents.map((p) => <li key={p}>{p}</li>)}
          </ul>
          <p className="text-neutral-500 mt-1">{template.naming}</p>
        </div>
        <div>
          <div className="text-neutral-500 font-mono uppercase mb-1">Create</div>
          <Steps steps={template.create} />
        </div>
        <div>
          <div className="text-neutral-500 font-mono uppercase mb-1">Remove</div>
          {typeof template.remove === 'string'
            ? <p className="text-neutral-300">{template.remove}</p>
            : <Steps steps={template.remove} />}
        </div>
      </div>
      {options.map((o) => (
        <details key={o.name} className="border-t border-line pt-2">
          <summary className="cursor-pointer text-sm">
            <span className="font-mono text-neutral-200">{o.index}={o.label}</span>
            {o.description && <span className="text-neutral-400"> — {o.description}</span>}
          </summary>
          <div className="mt-2 overflow-x-auto">
            <EntryTable entries={o.entries.filter((e) => matches(e, query))} live={false} />
          </div>
        </details>
      ))}
    </section>
  );
}

/**
 * Searchable reference to the parameter tree: every live path with its type, range, default,
 * options, key bindings and description, and the templates for creating waves, animation
 * packages and tab generators.
 */
export function ReferenceSection() {
  const [reference, setReference] = useState<ParamReference | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [live, setLive] = useState(false);
  const [query, setQuery] = useState('');

  useEffect(() => {
    getReference(live)
      .then((r) => { setReference(r); setError(null); })
      .catch((e: unknown) => setError(e instanceof Error ? e.message : String(e)));
  }, [live]);

  const entries = useMemo(
    () => (reference ? reference.entries.filter((e) => matches(e, query)) : []),
    [reference, query],
  );

  if (error) return <p className="text-red-400">{error}</p>;
  if (!reference) return <p className="text-neutral-500">Loading reference…</p>;

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-4">
        <input
          type="search"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="Search paths, descriptions, keys…"
          className="flex-1 max-w-xl bg-panel border border-line rounded px-3 py-1.5 text-sm text-neutral-200 placeholder:text-neutral-600"
        />
        <label className="flex items-center gap-2 text-sm text-neutral-400">
          <input type="checkbox" checked={live} onChange={(e) => setLive(e.target.checked)} />
          Live values
        </label>
        <span className="text-xs text-neutral-500">
          {entries.length} of {reference.entries.length} paths
        </span>
      </div>

      <section className="space-y-2">
        <h2 className="font-mono uppercase tracking-wide text-sm text-neutral-400">Parameters</h2>
        <p className="text-xs text-neutral-500">
          Set an enum by its option index. "not saved" values are left out of screen configs.
        </p>
        <div className="overflow-x-auto">
          <EntryTable entries={entries} live={live} />
        </div>
      </section>

      <section className="space-y-3">
        <h2 className="font-mono uppercase tracking-wide text-sm text-neutral-400">Templates</h2>
        {reference.templates.map((t) => <TemplateCard key={t.kind} template={t} query={query} />)}
      </section>
    </div>
  );
}
