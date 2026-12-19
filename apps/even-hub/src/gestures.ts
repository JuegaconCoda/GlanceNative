// SPDX-License-Identifier: GPL-3.0-only
import { OsEventTypeList } from '@evenrealities/even_hub_sdk';
import type { EvenHubEvent } from '@evenrealities/even_hub_sdk';

// Protobuf may omit CLICK_EVENT (zero). Only default INSIDE a present envelope.
export function inputType(event: EvenHubEvent): OsEventTypeList | null {
  const envelopes = [event.sysEvent, event.textEvent, event.listEvent].filter(value => value != null);
  if (!envelopes.length) return null;
  const types = envelopes.map(value => value.eventType ?? OsEventTypeList.CLICK_EVENT);
  if (types.includes(OsEventTypeList.DOUBLE_CLICK_EVENT)) return OsEventTypeList.DOUBLE_CLICK_EVENT;
  return types[0];
}
