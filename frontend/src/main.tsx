import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import App from './App';
import './index.css';

function normalizeLegacyHash() {
  const entryMeta = document.querySelector('meta[name="app-entry"]')?.getAttribute('content');
  const isDemoEntry = entryMeta === 'demo' || location.pathname.endsWith('/demo.html');

  if (isDemoEntry && !location.hash.startsWith('#/demo')) {
    const query = location.search || '';
    history.replaceState(null, '', `${location.pathname}${query}#/demo${query}`);
    return;
  }

  // 兼容旧版 Hash（例如 /legacy/meeting/5 -> /app.html#meeting/5）
  if (location.hash.startsWith('#') && !location.hash.startsWith('#/')) {
    const raw = location.hash.slice(1);
    if (raw) {
      history.replaceState(null, '', `${location.pathname}${location.search}#/${raw}`);
    }
  }
}

normalizeLegacyHash();

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
