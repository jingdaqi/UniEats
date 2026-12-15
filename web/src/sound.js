// A merchant enables audio with a gesture so the browser permits playback.
export function chime(context, reminder) {
  if (!context || context.state !== "running") return;
  const gain = context.createGain();
  const start = context.currentTime;
  gain.gain.setValueAtTime(0.0001, start);
  gain.gain.exponentialRampToValueAtTime(0.09, start + 0.02);
  gain.gain.exponentialRampToValueAtTime(0.0001, start + 0.48);
  gain.connect(context.destination);
  const tone = context.createOscillator();
  tone.frequency.setValueAtTime(reminder ? 680 : 523.25, start);
  tone.frequency.setValueAtTime(reminder ? 523.25 : 783.99, start + 0.18);
  tone.connect(gain);
  tone.onended = () => {
    tone.disconnect();
    gain.disconnect();
  };
  tone.start(start);
  tone.stop(start + 0.5);
}
