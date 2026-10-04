interface DittoeEmptyStateProps {
  onCreate: () => void;
}

/** Canonical grammar: Documentation/everyarrow-docs/docs/concepts/dittoe.md. */
export default function DittoeEmptyState({ onCreate }: DittoeEmptyStateProps) {
  return (
    <section className="mx-auto flex max-w-3xl flex-col items-center gap-5 px-8 py-16 text-center text-slate-800">
      <h2 className="text-2xl font-semibold">Describe your data flow</h2>
      <svg
        viewBox="0 0 600 140"
        role="img"
        aria-label="E equals the sum of source FADS transferred through BAPPTE to target FADS"
        className="my-4 w-full max-w-xl text-black"
        fill="currentColor"
        fontFamily="Cambria Math, STIX Two Math, Times New Roman, serif"
      >
        <text x="12" y="94" fontSize="44" fontStyle="italic">E</text>
        <text x="57" y="94" fontSize="44">=</text>
        <text x="103" y="110" fontSize="112">∑</text>
        <text x="180" y="99" fontSize="72">(</text>
        <text x="208" y="94" fontSize="44" fontStyle="italic">
          S<tspan baselineShift="sub" fontSize="25">FADS</tspan>
        </text>
        <text x="381" y="53" textAnchor="middle" fontSize="34" fontStyle="italic">bappte</text>
        <path d="M 320 82 H 439 M 428 74 L 440 82 L 428 90" fill="none" stroke="currentColor" strokeWidth="2.5" />
        <text x="452" y="94" fontSize="44" fontStyle="italic">
          T<tspan baselineShift="sub" fontSize="25">FADS</tspan>
        </text>
        <text x="562" y="99" fontSize="72">)</text>
      </svg>
      <p className="text-lg">Source → Target over FADS, executed through BAPPTE.</p>
      <p><strong>FADS:</strong> File, API, Database, Stream.</p>
      <p><strong>BAPPTE:</strong> Begin, Acquire, Process, Package, Transmit, End.</p>
      <p>Select an orchestration above, or create one to choose your source, target, and mappings.</p>
      <button type="button" onClick={onCreate} className="rounded bg-orange-500 px-5 py-3 font-medium text-white">
        Create orchestration
      </button>
    </section>
  );
}
