import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { SessionProvider } from './context/SessionContext';
import { ThemeProvider } from './context/ThemeContext';
import { ValidationRunProvider } from './context/ValidationRunContext';
import { DashboardPage } from './pages/DashboardPage';
import { ConnectRepositoryPage } from './pages/ConnectRepositoryPage';
import { DiscoveryPage } from './pages/DiscoveryPage';
import { BuildContextsPage } from './pages/BuildContextsPage';
import { DependencyGraphsPage } from './pages/DependencyGraphsPage';
import { UpgradeAnalysisPage } from './pages/UpgradeAnalysisPage';
import { AnalysisOverviewPage } from './pages/AnalysisOverviewPage';
import { ComparisonPage } from './pages/ComparisonPage';
import { ImpactSignaturesPage } from './pages/ImpactSignaturesPage';
import { ValidationPage } from './pages/ValidationPage';
import { ReportPage } from './pages/ReportPage';

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      refetchOnWindowFocus: false,
    },
  },
});

export function AppRoutes() {
  return (
    <Routes>
      <Route path="/" element={<DashboardPage />} />
      <Route path="/connect" element={<ConnectRepositoryPage />} />

      {/* Project-scoped routes */}
      <Route path="/discovery" element={<DiscoveryPage />} />
      <Route path="/projects/:projectId/discovery" element={<DiscoveryPage />} />

      <Route path="/contexts" element={<BuildContextsPage />} />
      <Route path="/projects/:projectId/contexts" element={<BuildContextsPage />} />

      <Route path="/graphs" element={<DependencyGraphsPage />} />
      <Route path="/projects/:projectId/graphs" element={<DependencyGraphsPage />} />

      <Route path="/upgrade" element={<UpgradeAnalysisPage />} />
      <Route path="/projects/:projectId/upgrade" element={<UpgradeAnalysisPage />} />

      {/* Analysis-scoped routes */}
      <Route path="/analysis/:analysisId" element={<AnalysisOverviewPage />} />

      <Route path="/comparison" element={<ComparisonPage />} />
      <Route path="/analysis/:analysisId/comparison" element={<ComparisonPage />} />

      <Route path="/signatures" element={<ImpactSignaturesPage />} />
      <Route path="/analysis/:analysisId/signatures" element={<ImpactSignaturesPage />} />

      <Route path="/validation" element={<ValidationPage />} />
      <Route path="/analysis/:analysisId/validation" element={<ValidationPage />} />

      <Route path="/report" element={<ReportPage />} />
      <Route path="/analysis/:analysisId/report" element={<ReportPage />} />

      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}

export default function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <ThemeProvider>
        <SessionProvider>
          <ValidationRunProvider>
            <BrowserRouter>
              <AppRoutes />
            </BrowserRouter>
          </ValidationRunProvider>
        </SessionProvider>
      </ThemeProvider>
    </QueryClientProvider>
  );
}
