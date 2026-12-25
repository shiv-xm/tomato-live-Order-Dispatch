import { useEffect, useRef } from 'react';
import L from 'leaflet';

export interface MapMarker {
  id: string;
  lat: number;
  lng: number;
  kind: 'restaurant' | 'customer' | 'rider' | 'pin';
  label?: string;
  sublabel?: string;
  onClick?: () => void;
}

interface MapViewProps {
  center?: [number, number];
  zoom?: number;
  markers: MapMarker[];
  polyline?: Array<[number, number]>;
  heightClass?: string;
  onPickLocation?: (lat: number, lng: number) => void;
  fitBounds?: boolean;
}

function makeIcon(kind: MapMarker['kind']): L.DivIcon {
  if (kind === 'rider') {
    return L.divIcon({
      className: 'tomato-pin',
      html: `<div class="rider-pulse relative flex h-9 w-9 items-center justify-center rounded-full border-2 border-white bg-tomato-500 text-white shadow-lg">
        <svg xmlns="http://www.w3.org/2000/svg" width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><circle cx="18.5" cy="17.5" r="3.5"/><circle cx="5.5" cy="17.5" r="3.5"/><circle cx="15" cy="5" r="1"/><path d="M12 17.5V14l-3-3 4-3 2 3h2"/></svg>
      </div>`,
      iconSize: [36, 36],
      iconAnchor: [18, 18],
    });
  }
  if (kind === 'restaurant') {
    return L.divIcon({
      className: 'tomato-pin',
      html: `<div class="flex h-8 w-8 items-center justify-center rounded-full border-2 border-white bg-amber-500 text-white shadow-md">
        <svg xmlns="http://www.w3.org/2000/svg" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M3 2v7c0 1.1.9 2 2 2h4a2 2 0 0 0 2-2V2"/><path d="M7 2v20"/><path d="M21 15V2v0a5 5 0 0 0-5 5v6c0 1.1.9 2 2 2h3Zm0 0v7"/></svg>
      </div>`,
      iconSize: [32, 32],
      iconAnchor: [16, 16],
    });
  }
  if (kind === 'customer') {
    return L.divIcon({
      className: 'tomato-pin',
      html: `<div class="flex h-8 w-8 items-center justify-center rounded-full border-2 border-white bg-emerald-600 text-white shadow-md">
        <svg xmlns="http://www.w3.org/2000/svg" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8"/><path d="M3 10a2 2 0 0 1 .709-1.528l7-5.999a2 2 0 0 1 2.582 0l7 5.999A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/></svg>
      </div>`,
      iconSize: [32, 32],
      iconAnchor: [16, 16],
    });
  }
  return L.divIcon({
    className: 'tomato-pin',
    html: `<div class="flex h-7 w-7 items-center justify-center rounded-full border-2 border-white bg-slate-900 text-white shadow-md">
      <div class="h-2.5 w-2.5 rounded-full bg-tomato-400"></div>
    </div>`,
    iconSize: [28, 28],
    iconAnchor: [14, 14],
  });
}

export function MapView({
  center = [19.076, 72.8777],
  zoom = 13,
  markers,
  polyline,
  heightClass = 'h-72',
  onPickLocation,
  fitBounds = true,
}: MapViewProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<L.Map | null>(null);
  const layerRef = useRef<L.LayerGroup | null>(null);
  const hasFittedRef = useRef(false);
  const onPickRef = useRef(onPickLocation);
  onPickRef.current = onPickLocation;

  useEffect(() => {
    if (!containerRef.current || mapRef.current) return;

    const map = L.map(containerRef.current, {
      center,
      zoom,
      zoomControl: true,
      scrollWheelZoom: true,
    });

      L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
        attribution: '&copy; OpenStreetMap contributors',
        maxZoom: 19,
      }).addTo(map);

      map.on('click', (e: L.LeafletMouseEvent) => {
        if (onPickRef.current) {
          onPickRef.current(
            Number(e.latlng.lat.toFixed(6)),
            Number(e.latlng.lng.toFixed(6))
          );
        }
      });

      layerRef.current = L.layerGroup().addTo(map);
      mapRef.current = map;

      return() => {
      map.remove();
      mapRef.current = null;
      layerRef.current = null;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    const map = mapRef.current;
    const layer = layerRef.current;
    if (!map || !layer) return;

    layer.clearLayers();

    if (polyline && polyline.length >= 2) {
      L.polyline(polyline, {
        color: '#e23744',
        weight: 3.5,
        opacity: 0.78,
        dashArray: '8 8',
      }).addTo(layer);
    }

    const bounds: Array<[number, number]> = [];
    for (const m of markers) {
      if (!Number.isFinite(m.lat) || !Number.isFinite(m.lng)) continue;
      bounds.push([m.lat, m.lng]);
      const marker = L.marker([m.lat, m.lng], { icon: makeIcon(m.kind) });
      if (m.label) {
        const safeSub = m.sublabel ? `<div style="font-size:11px;color:#64748b;margin-top:2px;">${escapeHtml(m.sublabel)}</div>` : '';
        marker.bindPopup(
          `<div style="min-width:120px;"><div style="font-weight:700;font-size:13px;color:#0f172a;">${escapeHtml(m.label)}</div>${safeSub}</div>`
        );
      }
      if (m.onClick) {
        marker.on('click', m.onClick);
      }
      marker.addTo(layer);
    }

    if (fitBounds && bounds.length >= 2) {
      if (!hasFittedRef.current || bounds.length <= 4) {
        map.fitBounds(L.latLngBounds(bounds).pad(0.28), { maxZoom: 15, animate: false });
        hasFittedRef.current = true;
      }
    } else if (bounds.length === 1 && !hasFittedRef.current) {
      map.setView(bounds[0], zoom);
      hasFittedRef.current = true;
    }
  }, [markers, polyline, fitBounds, zoom]);

  return (
    <div
      className={`relative w-full overflow-hidden rounded-2xl border border-slate-200 bg-slate-100 ${heightClass}`}
    >
      <div ref={containerRef} className="h-full w-full" />
      {onPickLocation && (
        <div className="pointer-events-none absolute left-3 top-3 z-[400] rounded-lg border border-slate-200/80 bg-white/95 px-2.5 py-1 text-[11px] font-semibold text-slate-700 shadow-sm backdrop-blur">
          Click map to drop pin
        </div>
      )}
    </div>
  );
}

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}
