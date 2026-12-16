// Line icons from the prototype (24px grid, stroke).
const I: Record<string, string> = {down:'M12 4v11M7 10l5 5 5-5M5 20h14',print:'M7 9V4h10v5M7 17H5a1 1 0 0 1-1-1v-6a1 1 0 0 1 1-1h14a1 1 0 0 1 1 1v6a1 1 0 0 1-1 1h-2M7 14h10v6H7z',tower:'M3 12h4l3-8 4 16 3-8h4',book:'M4 5h16M4 12h16M4 19h10',plus:'M12 5v14M5 12h14',rail:'M7 3h10a3 3 0 0 1 3 3v8a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3V6a3 3 0 0 1 3-3zM4 10h16M8 21l2-4M16 21l-2-4M8 14h.01M16 14h.01',alert:'M12 3l10 18H2zM12 10v4M12 17.5v.01',clock:'M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 7v5l3 2',audit:'M6 3h9l4 4v14H6zM9 12h7M9 16h7M9 8h3',gear:'M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6zM12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9L7 7M17 17l2.1 2.1M4.9 19.1L7 17M17 7l2.1-2.1',search:'M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0-14zM20 20l-4-4',truck:'M2 6h11v10H2zM13 10h4l4 4v2h-8M6 19a2 2 0 1 0 0-4a2 2 0 1 0 0 4zM17 19a2 2 0 1 0 0-4a2 2 0 1 0 0 4z',box:'M3 7l9-4 9 4v10l-9 4-9-4zM3 7l9 4 9-4M12 11v10',check:'M5 12l5 5 9-10',x:'M6 6l12 12M18 6L6 18',flag:'M5 21V4h11l-2 4 2 4H5',doc:'M6 3h9l4 4v14H6zM14 3v5h5',up:'M12 16V4M6 10l6-6 6 6M4 20h16',pin:'M12 21s-7-6-7-11a7 7 0 0 1 14 0c0 5-7 11-7 11zM12 8a2 2 0 1 0 0 4a2 2 0 1 0 0-4z',back:'M15 5l-7 7 7 7',link:'M10 14a4 4 0 0 0 6 0l3-3a4 4 0 0 0-6-6l-1 1M14 10a4 4 0 0 0-6 0l-3 3a4 4 0 0 0 6 6l1-1'};

export type IconName = keyof typeof I;

export function Icon({ n, s = 18 }: { n: string; s?: number }) {
  return (
    <svg width={s} height={s} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth={1.8}
      strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={I[n]} /></svg>
  );
}
