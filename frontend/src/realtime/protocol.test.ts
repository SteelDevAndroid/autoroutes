import { describe, expect, it } from 'vitest';
import { delta, metrics } from '../test-fixtures';
import { parseStreamMessage } from './protocol';

describe('parseStreamMessage', () => {
  it('accepts a well-formed delta', () => {
    const message = delta(3, [metrics('GL-1')]);
    expect(parseStreamMessage(JSON.stringify(message))).toEqual(message);
  });

  it.each([
    ['not json', '{'],
    ['unknown type', JSON.stringify({ type: 'boom', epoch: 'e', payload: {} })],
    ['delta without seq', JSON.stringify({ type: 'delta', epoch: 'e', payload: { stations: [] } })],
    ['delta without stations', JSON.stringify({ type: 'delta', epoch: 'e', seq: 1, payload: {} })],
    ['missing payload', JSON.stringify({ type: 'heartbeat', epoch: 'e' })],
  ])('rejects %s', (_, raw) => {
    expect(parseStreamMessage(raw)).toBeNull();
  });

  it('accepts traffic SSE deltas without a toll sequence number', () => {
    const deltaMsg = {
      type: 'traffic-delta',
      epoch: 'e1',
      sentAt: '2026-12-05T12:00:00Z',
      payload: {
        id: 'dir-qtv:S1:2026-12-05T12:00:00Z',
        sourceId: 'dir-qtv',
        siteId: 'S1',
        observedAt: '2026-12-05T12:00:00Z',
        periodSeconds: 360,
        speedKmh: null,
        flowVehPerHour: 420,
        trafficStatus: null,
        nature: 'OBSERVED',
      },
    };
    expect(parseStreamMessage(JSON.stringify(deltaMsg))).toEqual(deltaMsg);

    const eventMsg = {
      type: 'traffic-event',
      epoch: 'e1',
      sentAt: '2026-12-05T12:00:00Z',
      payload: { id: 'dir-events:SIT-1', sourceId: 'dir-events', removed: true },
    };
    expect(parseStreamMessage(JSON.stringify(eventMsg))).toEqual(eventMsg);

    const batchMsg = {
      type: 'traffic-delta',
      epoch: 'e1',
      sentAt: '2026-12-05T12:00:00Z',
      payload: { items: [deltaMsg.payload] },
    };
    expect(parseStreamMessage(JSON.stringify(batchMsg))).toEqual(batchMsg);
    expect(parseStreamMessage(JSON.stringify({ ...batchMsg, payload: { items: 'bad' } }))).toBeNull();
  });
});
