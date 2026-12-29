import { useEffect, useState, type FormEvent, type ReactNode } from 'react';
import { Navigate, NavLink, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import { useQueryClient } from '@tanstack/react-query';
import { useExceptions, useMe } from '../lib/queries';
import { api, ApiError, setUnauthorizedHandler } from '../lib/api';
import { Icon } from '../lib/icons';
import { Loading, Toasts } from '../lib/ui';
import { initials } from '../lib/format';
import type { Me } from '../lib/types';
import { LoginPage } from '../features/auth/LoginPage';
import { TowerPage } from '../features/tower/TowerPage';
import { BookingsPage } from '../features/bookings/BookingsPage';
import { NewBookingPage } from '../features/bookings/NewBookingPage';
import { DetailPage } from '../features/bookings/DetailPage';
import { RailPage } from '../features/rail/RailPage';
import { ExceptionsPage } from '../features/exceptions/ExceptionsPage';
import { ExtendPage } from '../features/extend/ExtendPage';
import { SettingsPage } from '../features/settings/SettingsPage';
import { LrTrackPage, TrackPage } from '../features/track/TrackPage';


export function App() {
  const nav = useNavigate();
  const qc = useQueryClient();
  useEffect(() => {
    setUnauthorizedHandler(() => {
      qc.clear();
      if (!location.pathname.startsWith('/login') && !location.pathname.startsWith('/t/')) nav('/login', { replace: true });
    });
  }, [nav, qc]);
  return (
    <>
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/t/b/:token" element={<TrackPage />} />
        <Route path="/t/lr/:token" element={<LrTrackPage />} />
        <Route path="/t/:token" element={<TrackPage />} />
        <Route path="/*" element={<Authed />} />
      </Routes>
      <Toasts />
    </>
  );
}

function Authed() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (me.error) {
    if (me.error instanceof ApiError && me.error.status === 401) return <Navigate to="/login" replace />;
    return <p className="err pad">Could not reach FreightFlow. Check your connection and reload.</p>;
  }
  return (
    <Shell me={me.data}>
      <Routes>
        <Route path="/" element={<Navigate to="/tower" replace />} />
        <Route path="/tower" element={<TowerPage />} />
        <Route path="/bookings" element={<BookingsPage />} />
        <Route path="/bookings/:id" element={<DetailPage />} />
        <Route path="/bookings/:id/:tab" element={<DetailPage />} />
        <Route path="/new" element={<NewBookingPage />} />
        <Route path="/rail" element={<RailPage />} />
        <Route path="/exceptions" element={<ExceptionsPage />} />
        <Route path="/extend" element={<ExtendPage />} />
        <Route path="/settings" element={me.data.user.admin ? <SettingsPage /> : <AdminOnly />} />
        <Route path="*" element={<p>Page not found. <NavLink to="/tower">Go to Control tower</NavLink></p>} />
      </Routes>
    </Shell>
  );
}


/** AUTH-012: Ops staff who open a Settings link see this instead of the screen. */
function AdminOnly() {
  return <section className="card pad"><h1>Settings</h1><p className="sub">Admins only. Ask your FreightFlow admin to change settings.</p></section>;
}

function Shell({ me, children }: { me: Me; children: ReactNode }) {
  const exc = useExceptions();
  const nav = useNavigate();
  const loc = useLocation();
  const qc = useQueryClient();
  const [q, setQ] = useState('');
  useEffect(() => {
    const p = new URLSearchParams(loc.search);
    setQ(loc.pathname === '/bookings' ? p.get('q') ?? '' : '');
  }, [loc]);
  const count = exc.data?.length ?? 0;
  const items: [string, string, string, number?][] = [
    ['/tower', 'Control tower', 'tower'], ['/bookings', 'Bookings', 'book'], ['/new', 'New booking', 'plus'],
    ['/rail', 'Rail tracker', 'rail'], ['/exceptions', 'Exceptions', 'alert', count], ['/extend', 'Auto-extend', 'clock'],
    ...(me.user.admin ? [['/settings', 'Settings', 'gear'] as [string, string, string]] : []),
  ];
  const search = (e: FormEvent) => {
    e.preventDefault();
    nav(q.trim() ? `/bookings?q=${encodeURIComponent(q.trim())}` : '/bookings');
  };
  const logout = async () => {
    try { await api.post('/api/v1/auth/logout'); } catch { /* signed out anyway */ }
    qc.clear();
    nav('/login', { replace: true });
  };
  const short = me.tenant.name.split(' ').slice(0, 2).join(' ');
  return (
    <div className="shell">
      <aside className="side">
        <div className="tenant"><div className="mark">{initials(short)}</div><div><b>{short}</b><small>GSTIN {me.tenant.gstin}</small></div></div>
        <nav className="nav" aria-label="Main">
          {items.map(([to, t, i, c]) => (
            <NavLink key={to} to={to} className={({ isActive }) => (isActive || (to === '/bookings' && loc.pathname.startsWith('/bookings/')) ? 'on' : '')}>
              <Icon n={i} /><span>{t}</span>{c ? <span className="n" aria-label={`${c} need attention`}>{c}</span> : null}
            </NavLink>
          ))}
        </nav>
        <div className="pw"><span>Powered by <b>FreightFlow</b></span></div>
      </aside>
      <div className="main">
        <header className="top">
          <form className="srch" role="search" onSubmit={search}>
            <Icon n="search" s={16} />
            <input aria-label="Search" placeholder="Search container, EWB, LR, RR, FNR, truck…" value={q} onChange={(e) => setQ(e.target.value)} />
          </form>
          <div className="who">
            <div className="av">{initials(me.user.name)}</div>
            <div className="tiny"><span className="strong">{me.user.name}</span><br />{me.user.role}</div>
            <button className="sec sm" onClick={logout}>Sign out</button>
          </div>
        </header>
        <main className="page">{children}</main>
      </div>
    </div>
  );
}
