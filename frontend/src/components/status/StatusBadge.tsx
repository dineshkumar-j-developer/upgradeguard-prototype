import { Badge, type BadgeVariant } from '../ui/Badge';
import type {
  EffectiveModelStatus,
  ResolutionStatus,
  ValidationBuildOutcome,
  ValidationStatus,
} from '../../types/api';

export function OverallStatusBadge({ status }: { status: string | null | undefined }) {
  if (!status) return <Badge variant="neutral">UNKNOWN</Badge>;
  const map: Record<string, { variant: BadgeVariant; label: string }> = {
    READY_FOR_REVIEW: { variant: 'success', label: 'READY FOR REVIEW' },
    ATTENTION_REQUIRED: { variant: 'warning', label: 'ATTENTION REQUIRED' },
    VALIDATION_FAILED: { variant: 'danger', label: 'VALIDATION FAILED' },
    INCOMPLETE_RESOLUTION: { variant: 'danger', label: 'INCOMPLETE RESOLUTION' },
  };
  const entry = map[status] ?? { variant: 'neutral', label: status };
  return <Badge variant={entry.variant}>{entry.label}</Badge>;
}

export function ResolutionStatusBadge({
  status,
}: {
  status: ResolutionStatus | EffectiveModelStatus | null | undefined;
}) {
  if (!status) return <Badge variant="neutral">UNKNOWN</Badge>;
  const map: Record<string, BadgeVariant> = {
    SUCCESS: 'success',
    PARTIAL: 'warning',
    FAILED: 'danger',
  };
  return <Badge variant={map[status] ?? 'neutral'}>{status}</Badge>;
}

export function ValidationStatusBadge({ status }: { status: ValidationStatus }) {
  const map: Record<ValidationStatus, { variant: BadgeVariant; label: string }> = {
    ACTUAL: { variant: 'success', label: 'ACTUAL (Docker)' },
    SIMULATED: { variant: 'warning', label: 'SIMULATED (Static)' },
    NOT_PERFORMED: { variant: 'neutral', label: 'NOT PERFORMED' },
  };
  const entry = map[status] ?? { variant: 'neutral', label: status };
  return <Badge variant={entry.variant}>{entry.label}</Badge>;
}

export function BuildOutcomeBadge({ outcome }: { outcome: ValidationBuildOutcome }) {
  const map: Record<ValidationBuildOutcome, BadgeVariant> = {
    SUCCESS: 'success',
    FAILURE: 'danger',
    TIMEOUT: 'warning',
    NOT_APPLICABLE: 'neutral',
  };
  return <Badge variant={map[outcome] ?? 'neutral'}>{outcome.replace('_', ' ')}</Badge>;
}

export function overallStatusDescription(status: string | null | undefined): string {
  switch (status) {
    case 'READY_FOR_REVIEW':
      return 'No resolution failures, conflicts, or validation failures were reported. Review the report before applying the upgrade.';
    case 'ATTENTION_REQUIRED':
      return 'Potential conflicts were detected or actual Docker validation has not been executed. Manual review is required.';
    case 'VALIDATION_FAILED':
      return 'One or more representative-context validations failed or timed out. Do not treat this upgrade as verified.';
    case 'INCOMPLETE_RESOLUTION':
      return 'One or more dependency graphs failed or resolved only partially. Results are incomplete.';
    default:
      return 'Analysis status reported by the backend.';
  }
}
