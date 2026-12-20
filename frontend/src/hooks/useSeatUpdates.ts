import { useEffect, useRef, useState } from 'react';
import { Client } from '@stomp/stompjs';
import { env } from '../config/env';
import { SeatUpdateMessage } from '../api/types';

export type WsConnectionState = 'connecting' | 'connected' | 'disconnected';

/**
 * Subscribes to live seat availability updates via plain STOMP WebSocket on
 * `/topic/showtimes/{showtimeId}/seats`.
 */
export function useSeatUpdates(
  showtimeId: number | undefined,
  onUpdate: (message: SeatUpdateMessage) => void
): WsConnectionState {
  const [state, setState] = useState<WsConnectionState>('disconnected');
  const callbackRef = useRef(onUpdate);
  callbackRef.current = onUpdate;

  useEffect(() => {
    if (!showtimeId || Number.isNaN(showtimeId)) {
      return;
    }

    setState('connecting');

    const client = new Client({
      brokerURL: env.wsUrl,
      reconnectDelay: 3000,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      onConnect: () => {
        setState('connected');
        client.subscribe(`/topic/showtimes/${showtimeId}/seats`, (frame) => {
          try {
            const payload = JSON.parse(frame.body) as SeatUpdateMessage;
            callbackRef.current(payload);
          } catch (err) {
            console.warn('Invalid seat update STOMP message:', err);
          }
        });
      },
      onDisconnect: () => setState('disconnected'),
      onWebSocketClose: () => setState('disconnected'),
      onStompError: (frame) => {
        console.warn('STOMP error:', frame.headers['message']);
        setState('disconnected');
      },
    });

    client.activate();

    return () => {
      client.deactivate();
    };
  }, [showtimeId]);

  return state;
}
