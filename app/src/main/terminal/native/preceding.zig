
export fn runner_restore_snapshot(terminal: Terminal, cp: i32) void {
    const wrapper = terminal orelse return;
    // The formatter's last glyph may not be the host's CSI b repeat character.
    wrapper.terminal.previous_char = if (cp < 0) null else @intCast(cp);
    // The formatter emits the desktop's entire OSC 4 palette. Restore the
    // local theme without injecting escapes into a partial parser sequence.
    for (0..16) |i| wrapper.terminal.colors.palette.reset(@intCast(i));
    wrapper.terminal.flags.dirty.palette = true;
}
