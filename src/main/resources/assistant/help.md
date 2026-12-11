# PayFlow help
Read by the assistant's searchHelp tool. Each "## " heading starts a section. Placeholders in the
sections are filled in from application.properties when the app starts, so the help always matches the
real rules. No customer data here.

## Transfers
Use the Transfer button on the Overview page or on an account card. Choose one of your own accounts to send
from, enter the account number to send to and the amount (up to 2 decimal places). You can send to any active
PayFlow account, including your own other accounts, but not to the same account. A transfer fails if the
balance is too low, if it would go over the daily transfer limit, or during a cooling period after a contact
change if it is above the cooling period limit.

## Deposits and withdrawals
Use the Deposit or Withdraw button on the Overview page or on an account card, choose the account and enter
the amount (up to 2 decimal places). You can only deposit to and withdraw from your own accounts. A withdrawal
cannot be more than the balance. During a cooling period after a contact change, a withdrawal above the
cooling period limit is blocked.

## Daily transfer limit
Each account can send at most INR ${payments.transfer.daily-limit} a day by transfers. The limit resets at
midnight (server time). Deposits and withdrawals do not count towards it. Ask the assistant how much you can
still transfer today.

## Opening an account
Use the New account button on the Overview page, or Open new account on the Accounts page. There are three
account types: Savings, Current and Salary. You can have one account of each type. A new account starts with a
zero balance and gets its account number automatically.

## Registering for online banking
Choose "Register for online banking" on the login page. Enter your name, email, phone number, a password and
the type of your first account, which is opened for you. The password must be 8 to 64 characters with an
uppercase letter, a lowercase letter, a number and a special character. The email must end in one of the
allowed email domains.

## Logging in and account lockout
Log in with your email and password. After ${payments.auth.max-login-attempts} wrong passwords in a row your
online banking is locked for ${payments.auth.lock-minutes} minutes. You are logged out automatically after
${server.servlet.session.timeout} without activity.

## Changing your email or phone number
This can't be done from the dashboard yet. When you change your email or phone number, a one-time password
(OTP) is sent to the new email or phone. It is valid for ${payments.contact-change.otp-validity-minutes}
minutes, and after ${payments.contact-change.max-otp-attempts} wrong tries the request ends and you have to
start again. Your old email or phone gets a message when the change is done. A new email must use one of the
allowed email domains. A cooling period starts after the change.

## Cooling period after a contact change
For ${payments.contact-change.cooling-period-hours} hours after your email or phone number is changed, every
withdrawal or transfer above INR ${payments.contact-change.cooling-period-limit} is blocked. This protects you if
someone else changed your details. Smaller payments still work. Ask the assistant whether a cooling period is
active and when it ends.

## Allowed email domains
New customers, and customers changing their email, must use an email address ending in one of these
domains: ${payments.customer.allowed-email-domains}.
