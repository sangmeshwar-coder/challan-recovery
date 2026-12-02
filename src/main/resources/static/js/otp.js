// Six single-digit boxes -> one hidden "code" field. Supports typing, backspace and pasting a full code.
document.querySelectorAll('.otp-form').forEach(function(form) {
    var boxes = Array.prototype.slice.call(form.querySelectorAll('.otp-box'));
    var hidden = form.querySelector('input[name=code]');
    if (boxes.length) boxes[0].focus();
    boxes.forEach(function(b, i) {
        b.addEventListener('input', function() {
            b.value = b.value.replace(/\D/g, '');
            if (b.value && boxes[i + 1]) boxes[i + 1].focus();
        });
        b.addEventListener('keydown', function(e) {
            if (e.key === 'Backspace' && !b.value && boxes[i - 1]) boxes[i - 1].focus();
        });
        b.addEventListener('paste', function(e) {
            var t = ((e.clipboardData || window.clipboardData).getData('text') || '').replace(/\D/g, '').slice(0, 6);
            if (!t) return;
            e.preventDefault();
            t.split('').forEach(function(c, j) { boxes[j].value = c; });
            boxes[Math.min(t.length, 5)].focus();
        });
    });
    form.addEventListener('submit', function() {
        hidden.value = boxes.map(function(b) { return b.value; }).join('');
    });
});

var toggle = document.getElementById('toggleBackup');
if (toggle) {
    toggle.addEventListener('click', function(e) {
        e.preventDefault();
        var otp = document.getElementById('otpForm'), backup = document.getElementById('backupForm');
        var showBackup = backup.classList.contains('hide');
        backup.classList.toggle('hide', !showBackup);
        otp.classList.toggle('hide', showBackup);
        toggle.textContent = showBackup ? 'Use the authenticator app code instead' : 'Use a backup code instead';
    });
}
