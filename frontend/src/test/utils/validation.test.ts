import { describe, expect, it } from 'vitest';
import {
  analyzeProjectSchema,
  parseKeyValueLines,
  parseTokenList,
  upgradeProposalSchema,
  validationSchema,
} from '../../utils/validation';

describe('validation schemas and helpers', () => {
  it('accepts valid HTTPS GitHub repository URLs and rejects invalid ones', () => {
    expect(
      analyzeProjectSchema.safeParse({ repositoryUrl: 'https://github.com/owner/repo' }).success,
    ).toBe(true);
    expect(
      analyzeProjectSchema.safeParse({ repositoryUrl: 'http://example.com/repo' }).success,
    ).toBe(false);
    expect(analyzeProjectSchema.safeParse({ repositoryUrl: '' }).success).toBe(false);
  });

  it('validates Maven upgrade proposal coordinates and versions', () => {
    expect(
      upgradeProposalSchema.safeParse({
        groupId: 'com.fasterxml.jackson.core',
        artifactId: 'jackson-databind',
        proposedVersion: '2.18.3',
        contextIds: [],
        mavenCentralEnabled: true,
        allowPomRepositories: true,
        offline: false,
      }).success,
    ).toBe(true);

    expect(
      upgradeProposalSchema.safeParse({
        groupId: 'bad group id!',
        artifactId: 'artifact',
        proposedVersion: '1.0.0',
        contextIds: [],
        mavenCentralEnabled: true,
        allowPomRepositories: true,
        offline: false,
      }).success,
    ).toBe(false);

    expect(
      upgradeProposalSchema.safeParse({
        groupId: 'com.example',
        artifactId: 'demo',
        proposedVersion: '1.0.0;rm -rf /',
        contextIds: [],
        mavenCentralEnabled: true,
        allowPomRepositories: true,
        offline: false,
      }).success,
    ).toBe(false);
  });

  it('enforces validation goal allow-list, positive integer timeout, and unlimited option', () => {
    expect(
      validationSchema.safeParse({
        goal: 'test',
        unlimitedTimeout: false,
        timeoutSeconds: 600,
        simulateWhenUnavailable: false,
        networkIsolated: true,
      }).success,
    ).toBe(true);
    expect(
      validationSchema.safeParse({
        goal: 'test',
        unlimitedTimeout: false,
        timeoutSeconds: 1800,
        simulateWhenUnavailable: false,
        networkIsolated: true,
      }).success,
    ).toBe(true);
    expect(
      validationSchema.safeParse({
        goal: 'test',
        unlimitedTimeout: true,
        timeoutSeconds: undefined,
        simulateWhenUnavailable: false,
        networkIsolated: true,
      }).success,
    ).toBe(true);
    expect(
      validationSchema.safeParse({
        goal: 'test',
        unlimitedTimeout: false,
        timeoutSeconds: 0,
        simulateWhenUnavailable: false,
        networkIsolated: true,
      }).success,
    ).toBe(false);
    expect(
      validationSchema.safeParse({
        goal: 'test',
        unlimitedTimeout: false,
        timeoutSeconds: -10,
        simulateWhenUnavailable: false,
        networkIsolated: true,
      }).success,
    ).toBe(false);
    expect(
      validationSchema.safeParse({
        goal: 'test',
        unlimitedTimeout: false,
        timeoutSeconds: undefined,
        simulateWhenUnavailable: false,
        networkIsolated: true,
      }).success,
    ).toBe(false);
    expect(
      validationSchema.safeParse({
        goal: 'deploy',
        unlimitedTimeout: false,
        timeoutSeconds: 60,
        simulateWhenUnavailable: false,
        networkIsolated: true,
      }).success,
    ).toBe(false);
  });

  it('parses key=value lines and flags malformed entries', () => {
    const parsed = parseKeyValueLines('env=prod\njava.awt.headless=true\nbadline');
    expect(parsed.record).toEqual({ env: 'prod', 'java.awt.headless': 'true' });
    expect(parsed.invalidLines).toEqual(['badline']);
  });

  it('deduplicates token lists across commas and newlines', () => {
    expect(parseTokenList('linux, release\nlinux, ci')).toEqual(['linux', 'release', 'ci']);
  });
});
