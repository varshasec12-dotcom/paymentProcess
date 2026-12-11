// Ask PayFlow page: sends a question to POST /api/assistant/ask and shows the answer
(() => {
    const form = document.getElementById('askForm');
    const question = document.getElementById('askQuestion');
    const submit = document.getElementById('askSubmit');
    const answer = document.getElementById('askAnswer');
    const suggestions = document.querySelectorAll('[data-question]');
    const accountSelect = document.getElementById('askAccount');
    const TYPE_LABELS = { SAVINGS: 'Savings', CURRENT: 'Current', SALARY: 'Salary' };

    function toLogin(reason) {
        window.location.replace('/login.html' + (reason ? '?' + reason : ''));
    }

    function setAsking(asking) {
        submit.disabled = asking;
        suggestions.forEach(button => {
            button.disabled = asking;
        });
    }

    async function ask() {
        if (submit.disabled) {
            return;
        }
        const text = question.value.trim();
        if (!text) {
            Api.showMessage(answer, 'Type a question first.', 'error');
            question.focus();
            return;
        }

        setAsking(true);
        Api.showMessage(answer, 'Looking at your accounts...', 'info');
        try {
            // Only the account type is sent, never its number; left out means all accounts
            const body = accountSelect.value
                ? { question: text, accountType: accountSelect.value }
                : { question: text };
            const response = await Api.post('/api/assistant/ask', body);
            if (response.status === 401) {
                toLogin('expired');
                return;
            }
            if (response.ok) {
                // textContent only (via showMessage), never innerHTML: the answer is not trusted HTML
                const result = await response.json();
                Api.showMessage(answer, result.answer || 'No answer was returned. Please try again.', 'info');
            } else {
                // 400, 429 (too many questions) and 503 (assistant unavailable or busy) carry a message
                Api.showMessage(answer, await Api.errorMessage(response), 'error');
            }
        } catch {
            Api.showMessage(answer, 'Could not reach the server. Please try again.', 'error');
        } finally {
            setAsking(false);
        }
    }

    form.addEventListener('submit', event => {
        event.preventDefault();
        ask();
    });

    suggestions.forEach(button => {
        button.addEventListener('click', () => {
            question.value = button.dataset.question;
            ask();
        });
    });

    document.getElementById('logoutButton').addEventListener('click', async () => {
        try {
            await Api.post('/api/auth/logout');
        } finally {
            toLogin('loggedOut');
        }
    });

    // Fills the account picker, e.g. "Salary - XXXXXXXX0008" (shown only in the browser; the value sent
    // is the type). The page itself is public, so this also sends anyone who isn't logged in to the login
    // page straight away.
    async function loadAccounts() {
        const response = await Api.get('/api/me/accounts');
        if (response.status === 401) {
            toLogin('expired');
            return;
        }
        if (!response.ok) {
            return;
        }
        const accounts = await response.json();
        accounts.forEach(account => {
            const last4 = account.accountNumber.slice(-4);
            const option = document.createElement('option');
            option.value = account.accountType;
            option.textContent = (TYPE_LABELS[account.accountType] || account.accountType) + ' - '
                + 'X'.repeat(Math.max(0, account.accountNumber.length - 4)) + last4;
            accountSelect.append(option);
        });
    }

    loadAccounts().catch(() => {});
})();
