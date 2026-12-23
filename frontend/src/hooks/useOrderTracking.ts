import { useEffect, useRef, useState } from 'react';
import { API_BASE_URL } from '../lib/api';
import type { OrderStatus, TrackingEventItem } from '../types/api';

export interface LiveRiderCoords {
  latitude: number;
  longitude: number;
  etaMinutes: number | null;
  updatedAt: string;
}

export interface TrackingState {
  connected: boolean;
  reconnecting: boolean;
  error: string | null;
  status: OrderStatus | null;
  riderId: string | null;
  etaMinutes: number | null;
  riderLocation: LiveRiderCoords | null;
  events: TrackingEventItem[];
}

/**
 * Connects to GET /api/orders/{id}/track using fetch streaming so we can send
 * Authorization: Bearer <JWT> and Last-Event-ID replay headers (unsupported by EventSource).
 */
export function useOrderTracking(
  orderId: string | undefined,
  token: string | undefined,
  enabled = true
): TrackingState {
  const [state, setState] = useState<TrackingState>({
    connected: false,
    reconnecting: false,
    error: null,
    status: null,
    riderId: null,
    etaMinutes: null,
    riderLocation: null,
    events: [],
  });

  const lastEventIdRef = useRef<string | null>(null);

  useEffect(() => {
    if (!orderId || !token || !enabled) return;

    let cancelled = false;
    let controller: AbortController | null = null;
    let retryTimer: number | null = null;
    let retryAttempt = 0;

    const handleSseEvent = (eventName: string, rawData: string, id: string | null) => {
      if (id) lastEventIdRef.current = id;
      let data: Record<string, unknown> = {};
      try {
        data = JSON.parse(rawData) as Record<string, unknown>;
      } catch {
        data = { raw: rawData };
      }

      const timestamp = new Date().toISOString();
      setState((prev) => {
        const nextStatus =
          typeof data.status === 'string' ? (data.status as OrderStatus) : prev.status;
        const nextRiderId =
          typeof data.rider_id === 'string' ? data.rider_id : prev.riderId;
        const nextEta =
          typeof data.eta_minutes === 'number' ? data.eta_minutes : prev.etaMinutes;

        let nextLocation = prev.riderLocation;
        if (
          eventName === 'rider_location' &&
          typeof data.latitude === 'number' &&
          typeof data.longitude === 'number'
        ) {
          nextLocation = {
            latitude: data.latitude,
            longitude: data.longitude,
            etaMinutes: nextEta,
            updatedAt: timestamp,
          };
        }

        const eventKey = id ?? `${eventName}-${timestamp}-${prev.events.length}`;
        const events = [
          { id: eventKey, event: eventName, timestamp, data },
          ...prev.events,
        ].slice(0, 60);

        return {
          ...prev,
          status: nextStatus,
          riderId: nextRiderId,
          etaMinutes: nextEta,
          riderLocation: nextLocation,
          events,
        };
      });

      if (
        eventName === 'delivery_completed' ||
        data.status === 'DELIVERED' ||
        data.status === 'CANCELLED'
      ) {
        return true; // terminal
      }
      return false;
    };

    const connect = async () => {
      if (cancelled) return;
      controller = new AbortController();
      const headers: Record<string, string> = {
        Authorization: `Bearer ${token}`,
        Accept: 'text/event-stream',
      };
      if (lastEventIdRef.current) {
        headers['Last-Event-ID'] = lastEventIdRef.current;
      }

      try {
        const res = await fetch(`${API_BASE_URL}/api/orders/${orderId}/track`, {
          method: 'GET',
          headers,
          signal: controller.signal,
        });

        if (!res.ok || !res.body) {
          throw new Error(`SSE HTTP ${res.status}`);
        }

        retryAttempt = 0;
        setState((prev) => ({
          ...prev,
          connected: true,
          reconnecting: false,
          error: null,
        }));

        const reader = res.body.getReader();
        const decoder = new TextDecoder();
        let buffer = '';
        let currentEvent = 'message';
        let currentId: string | null = null;
        let dataLines: string[] = [];
        let reachedTerminal = false;

        while (!cancelled) {
          const { value, done } = await reader.read();
          if (done) break;
          buffer += decoder.decode(value, { stream: true });

          const lines = buffer.split(/\r?\n/);
          buffer = lines.pop() ?? '';

          for (const line of lines) {
            if (line === '') {
              if (dataLines.length > 0) {
                const isTerm = handleSseEvent(currentEvent, dataLines.join('\n'), currentId);
                if (isTerm) reachedTerminal = true;
              }
              currentEvent = 'message';
              currentId = null;
              dataLines = [];
            } else if (line.startsWith(':')) {
              // SSE comment / heartbeat
            } else if (line.startsWith('event:')) {
              currentEvent = line.slice(6).trim();
            } else if (line.startsWith('id:')) {
              currentId = line.slice(3).trim();
            } else if (line.startsWith('data:')) {
              dataLines.push(line.slice(5).trimStart());
            }
          }
        }

        if (!cancelled) {
          setState((prev) => ({ ...prev, connected: false }));
          if (!reachedTerminal) {
            scheduleReconnect();
          }
        }
      } catch (err) {
        if (cancelled) return;
        setState((prev) => ({
          ...prev,
          connected: false,
          reconnecting: true,
          error: err instanceof Error ? err.message : 'Stream disconnected',
        }));
        scheduleReconnect();
      }
    };

    const scheduleReconnect = () => {
      if (cancelled) return;
      retryAttempt += 1;
      const delayMs = Math.min(10000, 1000 * 2 ** Math.min(retryAttempt - 1, 4));
      setState((prev) => ({ ...prev, reconnecting: true }));
      retryTimer = window.setTimeout(connect, delayMs);
    };

    lastEventIdRef.current = null;
    connect();

    return () => {
      cancelled = true;
      if (controller) controller.abort();
      if (retryTimer) window.clearTimeout(retryTimer);
    };
  }, [orderId, token, enabled]);

  return state;
}
