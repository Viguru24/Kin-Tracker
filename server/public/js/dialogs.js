/**
 * Native <dialog> Modal Controls & Light-Dismiss Fallback
 */

export function openDialog(dialogEl) {
    if (!dialogEl) return;
    if (typeof dialogEl.showModal === 'function') {
        if (!dialogEl.open) dialogEl.showModal();
    } else {
        dialogEl.setAttribute('open', '');
    }
}

export function closeDialog(dialogEl) {
    if (!dialogEl) return;
    if (typeof dialogEl.close === 'function') {
        if (dialogEl.open) dialogEl.close();
        dialogEl.returnValue = '';
    } else {
        dialogEl.removeAttribute('open');
    }
}

export function setupDialogControls(authModal) {
    document.querySelectorAll('[data-close]').forEach((btn) => {
        btn.addEventListener('click', () => {
            const modalId = btn.getAttribute('data-close');
            const target = document.getElementById(modalId);
            if (target) closeDialog(target);
        });
    });

    if (authModal) {
        authModal.addEventListener('cancel', (e) => e.preventDefault());
    }

    // Progressive-enhancement fallback for <dialog closedby="any">
    if (typeof HTMLDialogElement !== 'undefined' && !('closedBy' in HTMLDialogElement.prototype)) {
        const isOutside = (e, dialog) => {
            const r = dialog.getBoundingClientRect();
            return e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom;
        };
        document.querySelectorAll('dialog[closedby="any"]').forEach((dialog) => {
            let pressedOutside = false;
            dialog.addEventListener('pointerdown', (e) => {
                pressedOutside = isOutside(e, dialog);
            });
            dialog.addEventListener('pointerup', (e) => {
                if (pressedOutside && isOutside(e, dialog)) closeDialog(dialog);
            });
        });
    }
}
