import { useState } from 'react';
import { HashRouter, Navigate, Route, Routes, useNavigate } from 'react-router-dom';
import { QueryClientProvider } from '@tanstack/react-query';
import { Toaster } from 'sonner';
import { AppShell } from '@/components/layout/AppShell';
import { MeetingFormModal } from '@/components/meetings/MeetingFormModal';
import { TooltipProvider } from '@/components/ui/tooltip';
import { queryClient } from '@/lib/queryClient';
import { CalendarPage } from '@/pages/CalendarPage';
import { HomePage } from '@/pages/HomePage';
import { LoginPage } from '@/pages/LoginPage';
import { MeetingDetailPage } from '@/pages/MeetingDetailPage';
import { MeetingsPage } from '@/pages/MeetingsPage';
import { NotifyPage } from '@/pages/NotifyPage';
import { OrgPage } from '@/pages/OrgPage';
import { TodosPage } from '@/pages/TodosPage';
import { useAuthStore } from '@/stores/useAuthStore';
import { useUiStore } from '@/stores/useUiStore';

function ProtectedRoutes() {
  const user = useAuthStore((s) => s.user);
  const navigate = useNavigate();
  const [newMeetingOpen, setNewMeetingOpen] = useState(false);

  if (!user) {
    return <Navigate to="/login" replace />;
  }

  return (
    <>
      <Routes>
        <Route element={<AppShell onNewMeeting={() => setNewMeetingOpen(true)} />}>
          <Route path="/home" element={<HomePage onNewMeeting={() => setNewMeetingOpen(true)} />} />
          <Route
            path="/meetings"
            element={<MeetingsPage onNewMeeting={() => setNewMeetingOpen(true)} />}
          />
          <Route path="/meeting/:id" element={<MeetingDetailPage />} />
          <Route path="/todos" element={<TodosPage />} />
          <Route path="/calendar" element={<CalendarPage />} />
          <Route path="/org" element={<OrgPage />} />
          <Route path="/notify" element={<NotifyPage />} />
          <Route path="*" element={<Navigate to="/home" replace />} />
        </Route>
      </Routes>

      <MeetingFormModal
        open={newMeetingOpen}
        onOpenChange={setNewMeetingOpen}
        onSuccess={(meetingId, isEdit) => {
          if (!isEdit) navigate(`/meeting/${meetingId}`);
        }}
      />
    </>
  );
}

function AppRoutes() {
  const user = useAuthStore((s) => s.user);
  return (
    <Routes>
      <Route path="/login" element={user ? <Navigate to="/home" replace /> : <LoginPage />} />
      <Route path="/demo" element={<LoginPage autoDemo />} />
      <Route path="/*" element={<ProtectedRoutes />} />
    </Routes>
  );
}

export function App() {
  const theme = useUiStore((s) => s.theme);
  return (
    <QueryClientProvider client={queryClient}>
      <TooltipProvider delayDuration={250}>
        <HashRouter>
          <AppRoutes />
        </HashRouter>
        <Toaster theme={theme} position="top-center" offset={16} richColors closeButton />
      </TooltipProvider>
    </QueryClientProvider>
  );
}

export default App;
