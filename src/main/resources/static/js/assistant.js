// Ask PayFlow page: sends a question to POST /api/assistant/ask and shows the answer
(() => {
    const form = document.getElementById('askForm');
    const question = document.getElementById('askQuestion');
    const submit = document.getElementById('askSubmit');
    const answer = document.getElementById('askAnswer');
    const suggestions = document.querySelectorAll('[data-question]');
    const accountSelect = document.getElementById('askAccount');
    const confirmBox = document.getElementById('askConfirm');
    const confirmYes = document.getElementById('askConfirmYes');
    const confirmNo = document.getElementById('askConfirmNo');
    const TYPE_LABELS = { SAVINGS: 'Savings', CURRENT: 'Current', SALARY: 'Salary' };

    // The request for the current question, including the customer's answers to "Do you mean the account
    // ending ••5173?" (Yes -> accountDigits, No -> notAccountDigits); asked: the digits last asked about
    let pending = null;
    let asked = [];

    function toLogin(reason) {
        window.location.replace('/login.html' + (reason ? '?' + reason : ''));
    }

    function setAsking(asking) {
        [submit, confirmYes, confirmNo, ...suggestions].forEach(button => {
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
        // Only the account type is sent, never its number; left out (undefined) means all accounts
        pending = { question: text, accountType: accountSelect.value || undefined, accountDigits: [],
            notAccountDigits: [] };
        await send();
    }

    // Yes or No to "Do you mean the account ending ••5173?": sends the same question again with the answer
    async function answerConfirmation(isAccount) {
        if (!pending || submit.disabled) {
            return;
        }
        (isAccount ? pending.accountDigits : pending.notAccountDigits).push(...asked);
        await send();
    }

    async function send() {
        setAsking(true);
        confirmBox.hidden = true;
        Api.showMessage(answer, 'Looking at your accounts...', 'info');
        try {
            const response = await Api.post('/api/assistant/ask', pending);
            if (response.status === 401) {
                toLogin('expired');
                return;
            }
            if (response.ok) {
                // textContent only (via showMessage), never innerHTML: the answer is not trusted HTML
                const result = await response.json();
                Api.showMessage(answer, result.answer || 'No answer was returned. Please try again.', 'info');
                asked = Array.isArray(result.confirmAccountDigits) ? result.confirmAccountDigits : [];
                confirmBox.hidden = asked.length === 0;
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

    confirmYes.addEventListener('click', () => answerConfirmation(true));
    confirmNo.addEventListener('click', () => answerConfirmation(false));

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
