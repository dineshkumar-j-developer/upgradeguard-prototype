import { Alert } from '../ui/Alert';
import { InfoTip } from '../ui/Tooltip';

export function PrototypeBanner({ className }: { className?: string }) {
  return (
    <Alert variant="warning" className={className}>
      <div className="flex flex-wrap items-center gap-1.5 text-xs sm:text-sm">
        <span className="font-semibold">Prototype session:</span>
        <span>Data is stored in backend memory and clears on server restart.</span>
        <InfoTip
          label="Prototype storage"
          content="Discovery snapshots, build contexts, dependency graphs, and analyses live in PrototypeAnalysisStore without authentication."
        />
      </div>
    </Alert>
  );
}
