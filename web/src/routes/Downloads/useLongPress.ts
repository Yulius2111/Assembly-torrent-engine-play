import { useCallback, useEffect, useRef } from 'react';
import type React from 'react';

const DELAY_MS = 500;
const MOVE_TOLERANCE = 10;

// Tekan lama (500 ms) tanpa menggeser jari lebih dari 10 px. Dibuat sendiri (bukan pustaka) supaya ringan dan tidak mengganggu gulir.
// `consumeClick()` bernilai true tepat sekali setelah tekan lama terpicu: pakai di onClick untuk mengabaikan ketukan susulan.
const useLongPress = (onLongPress: () => void) => {
    const timer = useRef<number | null>(null);
    const origin = useRef<{ x: number, y: number } | null>(null);
    const fired = useRef(false);
    const callback = useRef(onLongPress);
    callback.current = onLongPress;

    const clear = useCallback(() => {
        if (timer.current !== null) {
            window.clearTimeout(timer.current);
            timer.current = null;
        }
        origin.current = null;
    }, []);

    useEffect(() => clear, [clear]);

    const onPointerDown = useCallback((event: React.PointerEvent) => {
        if (event.pointerType === 'mouse' && event.button !== 0) return;
        clear();
        fired.current = false;
        origin.current = { x: event.clientX, y: event.clientY };
        timer.current = window.setTimeout(() => {
            timer.current = null;
            fired.current = true;
            try { navigator.vibrate?.(20); } catch (_) { /* tidak didukung */ }
            callback.current();
        }, DELAY_MS);
    }, [clear]);

    const onPointerMove = useCallback((event: React.PointerEvent) => {
        const start = origin.current;
        if (start && Math.hypot(event.clientX - start.x, event.clientY - start.y) > MOVE_TOLERANCE) clear();
    }, [clear]);

    const onContextMenu = useCallback((event: React.MouseEvent) => {
        event.preventDefault();
    }, []);

    const consumeClick = useCallback(() => {
        const was = fired.current;
        fired.current = false;
        return was;
    }, []);

    return {
        handlers: { onPointerDown, onPointerMove, onPointerUp: clear, onPointerCancel: clear, onPointerLeave: clear, onContextMenu },
        consumeClick,
    };
};

export default useLongPress;
