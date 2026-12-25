import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { GitBranch, ArrowRight, CheckCircle2 } from 'lucide-react';
import { AppShell } from '../components/layout/AppShell';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '../components/ui/Card';
import { Input, Textarea } from '../components/ui/Field';
import { Button } from '../components/ui/Button';
import { Alert } from '../components/ui/Alert';
import { ErrorState, ProcessingNotice } from '../components/ui/Feedback';
import { DiagnosticsList } from '../components/ui/DiagnosticsList';
import { PrototypeBanner } from '../components/status/PrototypeBanner';
import { useAnalyzeProject } from '../api/queries';
import { useSession } from '../context/SessionContext';
import { analyzeProjectSchema, type AnalyzeProjectFormValues } from '../utils/validation';
import type { ProjectDiscoveryResponse } from '../types/api';

export function ConnectRepositoryPage() {
  const navigate = useNavigate();
  const { recordProject } = useSession();
  const analyzeMutation = useAnalyzeProject();
  const [result, setResult] = useState<ProjectDiscoveryResponse | null>(null);

  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<AnalyzeProjectFormValues>({
    resolver: zodResolver(analyzeProjectSchema),
    defaultValues: {
      repositoryUrl: '',
      name: '',
      description: '',
    },
  });

  const onSubmit = async (values: AnalyzeProjectFormValues) => {
    setResult(null);
    const envelope = await analyzeMutation.mutateAsync({
      repositoryUrl: values.repositoryUrl.trim(),
      name: values.name?.trim() || undefined,
      description: values.description?.trim() || undefined,
    });
    recordProject(envelope.data);
    setResult(envelope.data);
  };

  return (
    <AppShell
      title="Connect Repository"
      description="Analyze a public GitHub Maven repository to discover dependencies and profiles."
      breadcrumbs={[{ label: 'Dashboard', to: '/' }, { label: 'Connect Repository' }]}
    >
      <div className="mx-auto max-w-3xl space-y-5">
        <PrototypeBanner />

        <Card>
          <CardHeader>
            <CardTitle>Repository Details</CardTitle>
            <CardDescription>
              Enter a public GitHub repository URL containing one or more Maven <code className="font-mono text-xs">pom.xml</code> files.
            </CardDescription>
          </CardHeader>
          <CardContent>
            <form onSubmit={handleSubmit(onSubmit)} noValidate className="space-y-4">
              <Input
                label="GitHub Repository URL"
                type="url"
                required
                placeholder="https://github.com/owner/repository"
                hint="Example: https://github.com/spring-projects/spring-petclinic"
                error={errors.repositoryUrl?.message}
                {...register('repositoryUrl')}
              />

              <Input
                label="Project Name (optional)"
                placeholder="e.g. Demo Maven Service"
                error={errors.name?.message}
                {...register('name')}
              />

              <Textarea
                label="Description (optional)"
                rows={2}
                placeholder="Short note about this analysis session"
                error={errors.description?.message}
                {...register('description')}
              />

              <div className="flex flex-wrap items-center justify-end gap-3 pt-2">
                <Button
                  type="submit"
                  loading={analyzeMutation.isPending}
                  icon={<GitBranch className="h-4 w-4" />}
                >
                  {analyzeMutation.isPending ? 'Analyzing Repository…' : 'Analyze Repository'}
                </Button>
              </div>
            </form>
          </CardContent>
        </Card>

        {analyzeMutation.isPending && (
          <ProcessingNotice
            title="Analyzing repository…"
            detail="Fetching repository metadata, POM files, dependencies, and Maven profiles."
          />
        )}

        {analyzeMutation.isError && (
          <ErrorState
            title="Repository analysis failed"
            error={analyzeMutation.error}
          />
        )}

        {result && (
          <Card className="border-emerald-200 dark:border-emerald-900">
            <CardHeader>
              <div className="flex items-center gap-2 text-emerald-700 dark:text-emerald-400">
                <CheckCircle2 className="h-5 w-5" aria-hidden="true" />
                <CardTitle>Repository Discovery Completed</CardTitle>
              </div>
              <CardDescription>
                Project ID <code className="font-mono text-xs">{result.projectId}</code>
              </CardDescription>
            </CardHeader>
            <CardContent className="space-y-4">
              <dl className="grid grid-cols-1 gap-3 text-sm sm:grid-cols-2 lg:grid-cols-3">
                <InfoItem label="Repository" value={`${result.owner ?? ''}/${result.repository ?? ''}`} mono />
                <InfoItem label="Default Branch" value={result.defaultBranch ?? '—'} mono />
                <InfoItem label="Commit SHA" value={result.commitSha ? result.commitSha.slice(0, 12) : '—'} mono />
                <InfoItem label="POM Files" value={String(result.mavenPomFiles.length)} />
                <InfoItem label="Direct Dependencies" value={String(result.directDependencies.length)} />
                <InfoItem label="Discovered Profiles" value={String(result.profiles.length)} />
              </dl>

              {result.diagnostics.length > 0 && (
                <div className="space-y-2">
                  <h4 className="text-sm font-medium text-slate-800 dark:text-slate-200">
                    Discovery Diagnostics
                  </h4>
                  <DiagnosticsList diagnostics={result.diagnostics} />
                </div>
              )}

              <Alert variant="info">
                Review discovered dependencies and Maven profiles before configuring an explicit build
                environment matrix.
              </Alert>

              <div className="flex justify-end">
                <Button
                  onClick={() => navigate(`/projects/${encodeURIComponent(result.projectId)}/discovery`)}
                  icon={<ArrowRight className="h-4 w-4" />}
                >
                  Continue to Project Discovery
                </Button>
              </div>
            </CardContent>
          </Card>
        )}
      </div>
    </AppShell>
  );
}

function InfoItem({ label, value, mono = false }: { label: string; value: string; mono?: boolean }) {
  return (
    <div className="rounded-lg bg-slate-50 px-3 py-2 dark:bg-slate-800/60">
      <dt className="text-xs text-slate-500 dark:text-slate-400">{label}</dt>
      <dd className={`mt-0.5 truncate font-medium text-slate-900 dark:text-slate-100 ${mono ? 'font-mono text-xs' : 'text-sm'}`}>
        {value || '—'}
      </dd>
    </div>
  );
}
