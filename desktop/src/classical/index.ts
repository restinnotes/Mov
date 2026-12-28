declare const __CLASSICAL_LOW_POWER__: boolean | undefined;

export const ClassicalLowPower = {
  get enabled(): boolean {
    return typeof __CLASSICAL_LOW_POWER__ !== 'undefined' ? __CLASSICAL_LOW_POWER__ : true;
  },
  get lyricsDisabled(): boolean {
    return this.enabled;
  },
  get dynamicBackgroundDisabled(): boolean {
    return this.enabled;
  },
  get waveformDisabled(): boolean {
    return this.enabled;
  },
  get audioReactiveDisabled(): boolean {
    return this.enabled;
  },
  get youtubePrewarmDisabled(): boolean {
    return this.enabled;
  },
};
