import {describeCallEnd, describeReject, formatDuration} from '../src/utils/messages';

describe('describeCallEnd', () => {
  it('stays silent when the user ended the call', () => {
    expect(describeCallEnd('local')).toBeNull();
  });
  it('explains network loss as an error', () => {
    expect(describeCallEnd('network-lost')?.kind).toBe('error');
  });
  it('mentions client isolation when media cannot connect', () => {
    expect(describeCallEnd('connection-failed')?.text).toMatch(/isolation/i);
  });
  it('has a fallback for unknown reasons', () => {
    expect(describeCallEnd('weird')?.text).toContain('weird');
  });
});

describe('describeReject', () => {
  it('maps busy', () => expect(describeReject('busy')).toMatch(/already in a call/));
});

describe('formatDuration', () => {
  it('pads minutes and seconds', () => expect(formatDuration(65)).toBe('01:05'));
});
