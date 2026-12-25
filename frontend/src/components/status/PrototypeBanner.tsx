import { Alert } from '../ui/Alert';

export function PrototypeBanner({ className }: { className?: string }) {
  return (
    <Alert variant="warning" title="Prototype Environment Notice" className={className}>
      This prototype stores discovery snapshots, build contexts, graphs, and analyses in backend
      memory (<code className="font-mono text-xs">PrototypeAnalysisStore</code>). Restarting the
      Spring Boot backend clears all active sessions. User authentication / JWT security is not
      implemented in this prototype.
    </Alert>
  );
}
