import { test } from 'node:test';
import assert from 'node:assert/strict';
import { OsEventTypeList, Sys_ItemEvent, Text_ItemEvent } from '@evenrealities/even_hub_sdk';
import { inputType } from '../src/gestures';

test('empty events never create phantom taps; omitted protobuf zero is a tap only in an envelope', () => {
  assert.equal(inputType({}), null);
  assert.equal(inputType({ jsonData: { unrelated: true } }), null);
  assert.equal(inputType({ sysEvent: new Sys_ItemEvent({}) }), OsEventTypeList.CLICK_EVENT);
});

test('double tap takes precedence and scroll is accepted from the text envelope', () => {
  assert.equal(inputType({
    sysEvent: new Sys_ItemEvent({ eventType: OsEventTypeList.CLICK_EVENT }),
    textEvent: new Text_ItemEvent({ eventType: OsEventTypeList.DOUBLE_CLICK_EVENT }),
  }), OsEventTypeList.DOUBLE_CLICK_EVENT);
  assert.equal(inputType({ textEvent: new Text_ItemEvent({ eventType: OsEventTypeList.SCROLL_TOP_EVENT }) }), OsEventTypeList.SCROLL_TOP_EVENT);
});
