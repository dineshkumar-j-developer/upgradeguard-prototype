import { z } from 'zod';

const MAVEN_COORD_REGEX = /^[A-Za-z0-9_.-]+$/;
const MAVEN_VERSION_REGEX = /^[A-Za-z0-9_.+-]+$/;
const GITHUB_URL_REGEX = /^https:\/\/(www\.)?github\.com\/[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+(\.git)?(\/.*)?$/i;

export const analyzeProjectSchema = z.object({
  repositoryUrl: z
    .string()
    .trim()
    .min(1, 'GitHub repository URL is required')
    .max(2048, 'Repository URL cannot exceed 2048 characters')
    .refine((value) => {
      try {
        const url = new URL(value);
        return url.protocol === 'https:' && GITHUB_URL_REGEX.test(value);
      } catch {
        return false;
      }
    }, 'Enter a valid HTTPS GitHub repository URL (e.g. https://github.com/owner/repo)'),
  name: z
    .string()
    .trim()
    .max(120, 'Name cannot exceed 120 characters')
    .optional(),
  description: z
    .string()
    .trim()
    .max(2000, 'Description cannot exceed 2000 characters')
    .optional(),
});

export type AnalyzeProjectFormValues = z.infer<typeof analyzeProjectSchema>;

export const supportedEnvironmentSchema = z.object({
  environmentId: z
    .string()
    .trim()
    .min(1, 'Environment ID is required')
    .max(100, 'Environment ID cannot exceed 100 characters'),
  jdkVersion: z.string().trim().max(64).optional(),
  osName: z.string().trim().max(64).optional(),
  osFamily: z.string().trim().max(64).optional(),
  osArch: z.string().trim().max(64).optional(),
  osVersion: z.string().trim().max(64).optional(),
  systemPropertiesText: z.string().optional(),
  userPropertiesText: z.string().optional(),
  explicitlyActiveProfilesText: z.string().optional(),
  explicitlyInactiveProfilesText: z.string().optional(),
  origin: z.string().trim().min(1, 'Origin is required'),
});

export type SupportedEnvironmentFormValues = z.infer<typeof supportedEnvironmentSchema>;

export const upgradeProposalSchema = z.object({
  groupId: z
    .string()
    .trim()
    .min(1, 'groupId is required')
    .regex(MAVEN_COORD_REGEX, 'groupId contains invalid Maven coordinate characters (allowed: A-Z, a-z, 0-9, _, ., -)'),
  artifactId: z
    .string()
    .trim()
    .min(1, 'artifactId is required')
    .regex(MAVEN_COORD_REGEX, 'artifactId contains invalid Maven coordinate characters (allowed: A-Z, a-z, 0-9, _, ., -)'),
  currentVersion: z.string().trim().optional(),
  proposedVersion: z
    .string()
    .trim()
    .min(1, 'proposedVersion is required')
    .regex(MAVEN_VERSION_REGEX, 'proposedVersion contains invalid version characters (allowed: A-Z, a-z, 0-9, _, ., +, -)'),
  type: z.string().trim().optional(),
  classifier: z.string().trim().optional(),
  contextIds: z.array(z.string()),
  mavenCentralEnabled: z.boolean(),
  allowPomRepositories: z.boolean(),
  offline: z.boolean(),
});

export type UpgradeProposalFormValues = z.infer<typeof upgradeProposalSchema>;

export const validationSchema = z
  .object({
    goal: z.enum(['validate', 'compile', 'test', 'verify']),
    unlimitedTimeout: z.boolean(),
    timeoutSeconds: z.preprocess(
      (value) => (value === '' || value === null || value === undefined ? undefined : value),
      z.coerce
        .number()
        .int('Timeout must be a whole number of seconds')
        .min(1, 'Timeout must be a positive integer (at least 1 second)')
        .optional(),
    ),
    simulateWhenUnavailable: z.boolean(),
    networkIsolated: z.boolean(),
  })
  .superRefine((data, ctx) => {
    if (!data.unlimitedTimeout) {
      if (data.timeoutSeconds === undefined || Number.isNaN(data.timeoutSeconds)) {
        ctx.addIssue({
          code: z.ZodIssueCode.custom,
          path: ['timeoutSeconds'],
          message: 'Enter a positive integer timeout in seconds or select Unlimited',
        });
      }
    }
  });

export type ValidationFormValues = z.infer<typeof validationSchema>;

/**
 * Parses lines of `key=value` text into a string dictionary.
 */
export function parseKeyValueLines(input: string | undefined): {
  record: Record<string, string>;
  invalidLines: string[];
} {
  const record: Record<string, string> = {};
  const invalidLines: string[] = [];
  if (!input || !input.trim()) {
    return { record, invalidLines };
  }

  for (const rawLine of input.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line) continue;
    const eqIndex = line.indexOf('=');
    if (eqIndex <= 0) {
      invalidLines.push(line);
      continue;
    }
    const key = line.slice(0, eqIndex).trim();
    const value = line.slice(eqIndex + 1).trim();
    if (!key) {
      invalidLines.push(line);
      continue;
    }
    record[key] = value;
  }

  return { record, invalidLines };
}

/**
 * Formats a dictionary back into `key=value` lines for editing.
 */
export function formatKeyValueLines(record: Record<string, string> | undefined): string {
  if (!record) return '';
  return Object.entries(record)
    .map(([k, v]) => `${k}=${v}`)
    .join('\n');
}

/**
 * Parses comma- or newline-separated identifiers into a deduplicated list.
 */
export function parseTokenList(input: string | undefined): string[] {
  if (!input || !input.trim()) return [];
  const seen = new Set<string>();
  const result: string[] = [];
  for (const part of input.split(/[\r\n,]+/)) {
    const token = part.trim();
    if (token && !seen.has(token)) {
      seen.add(token);
      result.push(token);
    }
  }
  return result;
}
