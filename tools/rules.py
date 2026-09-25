# -*- coding: utf-8 -*-
"""Single source of truth for SMS parsing. Kotlin is generated from this file."""

AMT = r'(?P<amt>-?\d[\d,]*(?:\.\d{1,2})?)'
# An account token: any run of 4 or more digits after the mask. The engine always
# takes the LAST four digits, so XX161111 gives 1111 and XXXXX424444 gives 4444.
ACC = r'(?P<acc>\d{4,})'

# The currencies a charge can be printed in. Rupees in either spelling, or a
# foreign code - the app converts a foreign charge to rupees by itself (see
# Fx.kt / Repo.convertForeign), so this list should match Fx.supported. A foreign
# code must not be the tail of a longer word, or "...CAD" in a merchant name
# would read as Canadian dollars.
FOREIGN_CODES = ['USD', 'EUR', 'GBP', 'SGD', 'AUD', 'CAD', 'CHF', 'JPY', 'HKD',
                 'THB', 'MYR', 'NZD']
CUR = r'(?P<cur>INR|Rs\.?|(?<![A-Za-z])(?:' + '|'.join(FOREIGN_CODES) + r'))'

BANK_TAGS = [
    ('HDFCBK', 'HDFC'), ('HDFCBN', 'HDFC'), ('HDFCBA', 'HDFC'), ('HDFCSL', 'HDFC'),
    ('KOTAKB', 'KOTAK'), ('KOTAKM', 'KOTAK'), ('KOTAK', 'KOTAK'),
    ('ICICIT', 'ICICI'), ('ICICIB', 'ICICI'), ('ICICIN', 'ICICI'), ('ICICI', 'ICICI'),
    ('UCOBNK', 'UCO'), ('UCOBK', 'UCO'),
    ('SBIINB', 'SBI'), ('SBIUPI', 'SBI'), ('CBSSBI', 'SBI'), ('ATMSBI', 'SBI'),
    ('SBIPSG', 'SBI'), ('SBIBNK', 'SBI'), ('SBICRD', 'SBICARD'), ('MYSBIC', 'SBICARD'),
    ('AXISBK', 'AXIS'), ('AXISBN', 'AXIS'), ('AXIS', 'AXIS'),
    ('IDFCTS', 'IDFC'),
]

NOISE = [
    # \bOTP\b alone misses "OTPs" (plural) - there's no word boundary between
    # "P" and "s", both being word characters, so a real message like "OTPs
    # are SECRET, do not disclose" slipped past this on its own.
    r'\bOTPs?\b', r'one[- ]time password', r'do not share',
    # A code/password message doesn't always say "OTP" - banks and payment
    # gateways also call it a "verification code" or similar, and it always
    # carries a short validity window. Catching that shape, rather than just
    # the word "OTP", is what keeps a differently-worded one from being read
    # as a completed transaction instead of a pending one.
    r'verification\s*code|security\s*code|authentication\s*code',
    r'valid\s+(for|till|until)\b|\bexpires?\s+(in|at|on)\b|will\s+expire',
    r'pre-?approved', r'\boffer\b', r'\beligible\b', r'click here',
    r'loan (facility|amount|appl)', r'personal loan', r'smartemi',
    r'lounge access', r'scheduled maintenance', r'foundation day',
    r'autopay mandate', r'standing instructions', r'\bcashback offer',
    r'know more', r'download.{0,20}app', r'\bwill be (deducted|debited)\b',
    r'thank you for calling', r'periodic updation', r'not registered',
    r'is due by|pay total due|kindly pay total due|amt due',
    r'\bstatement is sent\b',
    r'declined|failed due to|unsuccessful|insufficient',
    r'login alert|kyc record|survey|foreclosed|payee|card controls',
    r'registration for your|link request|limit modification',
    r'converted into EMI|EMI due on',
    r'mobile app|share your experience|login pin',
    r'email id|bounced|RELEASE_AMOUNT',
    r'successfully added your',
    r'reward points|UPI-Mandate|Mandate Cancelled|has requested Rs|cheques deposited',
    r'new hdfc bank app|increased limit|deactivated if|features and charges',
    r'Loan Acc .* closed|IT Refund',
    r'value your relationship|part payment clause|interaction experience',
    r'received today for processing|ASBA application',
    # A NEFT-completion notice names the money's destination, not the phone
    # owner's own balance. Without this, the generic fallback reads "credited
    # to Beneficiary AC NO. XXNNNN" as if XXNNNN were the user's own account
    # and invents a phantom account for whoever they paid.
    r'credited to Beneficiary',
    # SBI Card's "outstanding ... Ignore if already paid" dunning reminders
    # fire the generic direction-detector's bare "paid" on the disclaimer, not
    # a real payment. Scoped to "outstanding ... ignore if already paid"
    # together (not the bare disclaimer alone) because a real due-date
    # statement - e.g. Axis's AXIS_CC_DUE - can carry the same "Ignore if
    # already paid" boilerplate without ever mentioning "outstanding".
    r'outstanding.{0,300}ignore if already paid',
    # A monthly "credit balance available" restatement is the same
    # informational amount repeating every month, not a new payment.
    r'there is a credit balance of',
]
KEEP_OVERRIDE = [r'having balance Rs', r'Statement is sent', r'Amt Due']

BAL_AVL = r'Avl\.?\s*(?:Bal|bal|Balance)\.?\s*(?:in your A/c is\s*)?[:\s]*(?:INR|Rs)?\.?\s*(?P<bal>-?\d[\d,]*(?:\.\d{1,2})?)'
BAL_PLAIN = r'\bBal\.?[:\s]*(?:INR|Rs)?\.?\s*(?P<bal>-?\d[\d,]*(?:\.\d{1,2})?)'
AVL_LIMIT = r'(?:Avl|Available)\.?\s*(?:Limit|Lmt|LIMIT)\s*(?:IS)?[:\s]*(?:INR|Rs)?\.?\s*(?P<avl>-?\d[\d,]*(?:\.\d{1,2})?)'

# ---------------------------------------------------------------- transfer references
# A UTR is what ties the two halves of one transfer together: the sending bank's
# completion notice and the receiving bank's credit both print it. It is the only
# correlation key strong enough to move money on - amount and time are not, because
# two transfers of the same value on one day are ordinary.
#
# Prefer a per-rule pattern anchored to that bank's real template. REF below is only
# a fallback for a template nobody has sampled yet: it cannot allow spaces inside the
# capture, or "Txn No: ABC123 On 02-09-2026" swallows the date and correlates wrongly.
REF = (r'(?:UTR(?:\s*Ref)?|Txn\s*No|Transaction\s*No|RRN)\.?\s*:?\s*'
       r'(?P<ref>[A-Za-z0-9]{3,}(?:[-/][A-Za-z0-9]{2,}){0,3})(?![A-Za-z0-9])')
REF_HDFC_RTGS = r'Txn\s*No\.?\s*:?\s*(?P<ref>[A-Za-z0-9]+)(?![A-Za-z0-9])'
REF_KOTAK_RTGS = r'UTR\s*Ref\.?\s*:?\s*(?P<ref>[A-Za-z0-9]+)(?![A-Za-z0-9])'

# id, bank, kind, acct, pattern, extras
# Every pattern uses NAMED groups only. Group order can never break a rule again.
#
# Transfer extras, for the two-message RTGS/NEFT shape where a bank says "initiated"
# first and "completed" later. All bank-agnostic - the Kotlin reacts to the tags, never
# to a bank name, so another bank is a rules.py edit and nothing else:
#
#   'provisional'  this message alone must NOT move the balance (the transfer can still
#                  fail). Stored awaiting confirmation, visible in Review.
#   'confirms'     id of the provisional rule this message completes. Resolves exactly
#                  one pending row or goes to Review - it never guesses.
#   'transfer_out' / 'transfer_in'   the two legs of one transfer, paired by UTR only.
#   'quarantine'   loose catch for a wording variant the exact rule missed. Routes to
#                  Review so a completion notice can never be read as a credit.
#   'ref'          per-rule UTR pattern, anchored to that bank's template.
#
# BEFORE giving a bank a 'provisional' rule, check its real messages: if that bank also
# sends a routine "your account was debited" alert for the same transfer and that alert
# carries NO reference, nothing can correlate the two and the account is debited twice.
# Codegen cannot detect this - it has to be checked against samples.
#
# Split in two, matching the two separate engines this generates: BANK_RULES
# covers money moving in a bank account (including a debit card or FASTag tied
# to one), CARD_RULES covers a credit card's own balance. A rule's 'acct'
# ('BANK'/'FASTAG' vs 'CARD') is what decides which list it lives in.

def spend_pair(id_base, bank, kind, acct, card_words, block_word, extra=None):
    """Two rule tuples for the word-order pair HDFC uses for both its debit- and
    credit-card spend alerts: 'Spent Rs.X (On|From) <card_words> N At Y On <date>'
    and 'Rs.X spent on <card_words> N at Y on <date>'. id_base gets '2' appended
    for the second form; only the BLOCK CC/DC marker tells debit and credit apart."""
    ex = dict(extra or {})
    ex['require'] = r'BLOCK\s+' + block_word
    return [
        (id_base, bank, kind, acct,
         r'Spent\s+'+CUR+r'\s*'+AMT+r'\s+(?:On|From)\s+'+card_words+r'\s+[xX]*'+ACC+r'\s+At\s+(?P<party>.+?)\s+On\s',
         dict(ex)),
        (id_base + '2', bank, kind, acct,
         CUR+r'\s*'+AMT+r'\s+spent\s+on\s+'+card_words+r'\s+[xX]*'+ACC+r'\s+at\s+(?P<party>.+?)\s+on\s',
         dict(ex)),
    ]

BANK_RULES = [
 # ---------------------------------------------------------------- HDFC bank
 ('HDFC_UPI_OUT','HDFC','DEBIT','BANK',
  r'Sent\s+Rs\.?\s*'+AMT+r'\s+From\s+HDFC\s+Bank\s+A/C\s+[*xX]*'+ACC+r'\s+To\s+(?P<party>.+?)\s+On\s+\d',{}),
 ('HDFC_MANDATE_DR','HDFC','DEBIT','BANK',
  r'UPI\s+Mandate:\s*Sent\s+Rs\.?\s*'+AMT+r'\s+from\s+HDFC\s+Bank\s+A/c\s+[*xX]*'+ACC+r'\s+To\s+(?P<party>.+?)\s+\d',{}),
 ('HDFC_CREDIT_ALERT','HDFC','CREDIT','BANK',
  r'Rs\.?\s*'+AMT+r'\s+credited\s+to\s+HDFC\s+Bank\s+A/c\s+[xX]*'+ACC+r'(?:.*?from\s+VPA\s+(?P<party>\S+))?',{}),
 ('HDFC_DEPOSIT','HDFC','CREDIT','BANK',
  r'INR\s*'+AMT+r'\s+(?:deposited\s+in|in)\s+HDFC\s+Bank\s+A/c\s+[xX]*'+ACC,{'bal':BAL_AVL}),
 ('HDFC_DEBIT_UPD','HDFC','DEBIT','BANK',
  r'INR\s*'+AMT+r'\s+debited\s+from\s+HDFC\s+Bank\s+(?:A/c\s+)?[xX]*'+ACC,{'bal':BAL_AVL}),
 ('HDFC_NACH_DR','HDFC','DEBIT','BANK',
  r'INR\s*'+AMT+r'\s+deducted\s+from\s+HDFC\s+Bank\s+A/C\s+No\.?\s*[xX]*'+ACC+r'\s+towards\s+(?P<party>.+?)\s+UMRN',{}),
 ('HDFC_OB_DR','HDFC','DEBIT','BANK',
  r'Amt\s+Deducted!\s*Rs\.?\s*'+AMT+r'\s+from\s+your\s+HDFC\s+Bank\s+A/c\s+[xX]*'+ACC+r'\s+for\s+(?P<party>.+?)\s+via',{}),
 ('HDFC_OB_PAY','HDFC','DEBIT','BANK',
  r'Paid\s+Rs\.?\s*'+AMT+r'\s+For:\s*(?P<party>.+?)\s+From\s+HDFC\s+Bank\s+A/c\s+[xX]*'+ACC,{}),
 # HDFC RTGS, which is two messages. The first names the source account but proves
 # nothing - an RTGS can still fail after it is initiated - so it waits. The second
 # proves the money left but names no account, and carries the UTR. Together they
 # post one debit; alone, neither does.
 ('HDFC_RTGS_OUT','HDFC','DEBIT','BANK',
  r'RTGS\s+txn\s+initiated:?\s*Of\s+Rs\.?\s*'+AMT+r'\s+from\s+your\s+HDFC\s+Bank\s+A/c\s+[xX]*'+ACC,
  {'provisional':True,'transfer_out':True}),
 ('HDFC_RTGS_CONFIRM','HDFC','DEBIT','BANK',
  r'RTGS\s+Money\s+Deposited.*?INR\s*'+AMT+r'.*?To\s+(?P<party>[^~]+)',
  {'confirms':'HDFC_RTGS_OUT','ref':REF_HDFC_RTGS}),
 # Safety net for a reworded completion notice. Without it a variant falls through to
 # the generic fallback, which reads "Deposited" as money ARRIVING and invents a credit.
 # Tier ordering (see codegen) keeps this behind every exact rule, so it only ever
 # catches what they missed.
 ('HDFC_RTGS_QUARANTINE','HDFC','UNKNOWN','BANK',
  r'RTGS\b.*?(?:Money|Amount|Amt)\s+(?:Deposited|Credited|Transferred)',
  {'quarantine':True}),
 # HDFC debit card. The money leaves the bank account. "BLOCK DC" is the marker.
 ('HDFC_DC_ATM','HDFC','DEBIT','BANK',
  r'Rs\.?\s*'+AMT+r'\s+withdrawn\s+from\s+HDFC\s+Bank\s+Card\s+[xX]*'+ACC+r'\s+at\s+(?P<party>.+?)\s+on\s',
  {'bal':BAL_AVL,'via_card':True}),
 ('HDFC_DC_ATM2','HDFC','DEBIT','BANK',
  r'Withdrawn\s+Rs\.?\s*'+AMT+r'\s+From\s+HDFC\s+Bank\s+Card\s+[xX]*'+ACC+r'\s+At\s+(?P<party>.+?)\s+On\s',
  {'require':r'BLOCK\s+DC','bal':BAL_PLAIN,'via_card':True}),
 *spend_pair('HDFC_DC_SPEND', 'HDFC', 'DEBIT', 'BANK',
             r'HDFC\s+Bank\s+Card', 'DC', {'bal': BAL_PLAIN, 'via_card': True}),

 # ---------------------------------------------------------------- Kotak
 ('KOTAK_UPI_OUT','KOTAK','DEBIT','BANK',
  r'Sent\s+Rs\.?\s*'+AMT+r'\s+from\s+Kotak\s+Bank\s+A/?[Cc]\s+[xX]*'+ACC+r'\s+to\s+(?P<party>.+?)\s+on\s',{}),
 ('KOTAK_UPI_IN','KOTAK','CREDIT','BANK',
  r'Received\s+Rs\.?\s*'+AMT+r'\s+in\s+your\s+Kotak\s+Bank\s+A/?[Cc]\s+[xX]*'+ACC+r'\s+from\s+(?P<party>.+?)\s+on\s',{}),
 ('KOTAK_NACH_IN','KOTAK','CREDIT','BANK',
  r'INR\s*'+AMT+r'\s+is\s+credited\s+to\s+your\s+Account\s+[xX]*'+ACC+r'\s+on\s+\S+\s+towards\s+(?P<party>.+?)\s+Kotak',{}),
 # The receiving half of an RTGS. No waiting here: once the bank says credited, the
 # money has arrived. Party is the sender's name, and must not stop at the first "."
 # or "A. K. Sharma" is truncated to "A".
 ('KOTAK_RTGS_IN','KOTAK','CREDIT','BANK',
  r'Rs\.?\s*'+AMT+r'\s+credited\s+to\s+your\s+Kotak\s+Bank\s+a/c\s+[xX]*'+ACC+
  r'\s+via\s+RTGS\s+from\s+(?:beneficiary\s+)?(?P<party>.+?)\.?(?:\s*UTR\b|\Z)',
  {'transfer_in':True,'ref':REF_KOTAK_RTGS}),
 # Was r'via\s+(?P<party>\S+)', which matched ANY "via <token>" - that is how an RTGS
 # message ended up on a rule named NEFT, with "RTGS" captured as the payee. Requiring
 # the word NEFT is the actual fix; ordering alone would leave the next variant to
 # be mislabelled the same way.
 ('KOTAK_NEFT_IN','KOTAK','CREDIT','BANK',
  r'Rs\.?\s*'+AMT+r'\s+credited\s+to\s+your\s+Kotak\s+Bank\s+a/c\s+[xX]*'+ACC+
  r'\s+via\s+NEFT\b(?:\s+from\s+(?:beneficiary\s+)?(?P<party>.+?)\.?(?:\s*UTR\b|\Z))?',{}),
 ('KOTAK_EMI_DR','KOTAK','DEBIT','BANK',
  r'INR\s*'+AMT+r'\s+is\s+debited\s+from\s+Kotak\s+Bank\s+A/c\s+[xX]*'+ACC+r'\s+towards\s+(?P<party>.{1,60})',{}),
 ('KOTAK_EMI_DR2','KOTAK','DEBIT','BANK',
  r'Amount\s+of\s+Rs\.?\s*'+AMT+r'\s+has\s+been\s+debited\s+from\s+your\s+Kotak\s+bank\s+account\s+[xX]*'+ACC+r'\s+on\s+\S+\s+towards\s+(?P<party>.{1,60})',{}),
 ('KOTAK_PG_DR','KOTAK','DEBIT','BANK',
  r'Rs\.?\s*'+AMT+r'\s+debited\s+from\s+A/C\s+[xX]*'+ACC+r'\s+via\s+Kotak\s+Bank\s+(?P<party>PG)',{}),
 ('KOTAK_DC_SPEND','KOTAK','DEBIT','BANK',
  CUR+r'\s*'+AMT+r'\s+spent\s+(?:on|using)\s+Kotak\s+Bank\s+Debit\s+Card\s+[xX]*'+ACC+r'\s+(?:at|on)\s+(?P<party>.+?)\s+on\s',
  {'bal':BAL_AVL,'via_card':True}),

 # ---------------------------------------------------------------- UCO
 ('UCO_DR','UCO','DEBIT','BANK',
  r'A/c\s+[xX]*'+ACC+r'\s+Debited\s+with\s+Rs\.?\s*'+AMT,{'bal':BAL_AVL}),
 ('UCO_CR','UCO','CREDIT','BANK',
  r'A/c\s+[xX]*'+ACC+r'\s+Credited\s+with\s+Rs\.?\s*'+AMT,{'bal':BAL_AVL}),
 ('UCO_DR2','UCO','DEBIT','BANK',
  r'UCO\s+Bank\s+[Aa]/c\s+[xX]*'+ACC+r'\s+(?:has\s+been\s+Debited\s+with|is\s+debited\s+with)\s+Rs\.?\s*'+AMT,{'bal':BAL_AVL}),
 ('UCO_CR2','UCO','CREDIT','BANK',
  r'UCO\s+Bank\s+[Aa]/c\s+[xX]*'+ACC+r'\s+(?:has\s+been\s+Credited\s+with|is\s+credited\s+with)\s+Rs\.?\s*'+AMT,{'bal':BAL_AVL}),
 ('UCO_BAL','UCO','BALANCE','BANK',
  r'A/c\s+[\dxX]*'+ACC+r'\s+having\s+balance\s+Rs\.?\s*\.?(?P<bal>-?\d[\d,]*(?:\.\d{1,2})?)',{'no_amount':True}),

 # ---------------------------------------------------------------- SBI
 ('SBI_UPI_DR','SBI','DEBIT','BANK',
  r'A/C\s+[xX]*'+ACC+r'\s+debited\s+by\s+'+AMT+r'\s+on\s+date\s+\S+\s+trf\s+to\s+(?P<party>.+?)\s+Refno',{}),
 ('SBI_UPI_CR','SBI','CREDIT','BANK',
  r'A/C\s+[xX]*'+ACC+r'\s+credited\s+by\s+'+AMT+r'\s+on\s+date\s+\S+',{}),
 ('SBI_DR','SBI','DEBIT','BANK',
  r'A/?C\s+[xX]*'+ACC+r'\s+Debited\s+INR\s*'+AMT,{'bal':BAL_AVL}),
 ('SBI_CR','SBI','CREDIT','BANK',
  r'A/?C\s+[xX]*'+ACC+r'\s+Credited\s+INR\s*'+AMT,{'bal':BAL_AVL}),

 # ---------------------------------------------------------------- SBI Card
 # "...basis your Auto Debit request, your SBI Card outstanding of Rs.X will
 # get deducted on payment due date..." - a future-tense reminder, not a
 # completed debit. There's no UTR to pair it against the message that later
 # confirms the actual payment (SBICARD_PAY_AUTODEBIT, in CARD_RULES), so
 # unlike HDFC's RTGS pair this can't be a provisional/confirms match - it
 # can only ever be parked, never auto-resolved. Quarantining it here (the
 # same "never guess" net HDFC_RTGS_QUARANTINE uses) is what stops the
 # generic fallback from reading "will get deducted" as an already-completed
 # DEBIT.
 ('SBICARD_AUTODEBIT_DUE','SBICARD','UNKNOWN','BANK',
  r'SBI\s+Card\s+outstanding\s+of\s+Rs\.?\s*\d[\d,.]*\s+will\s+get\s+deducted\s+on\s+payment\s+due\s+date',
  {'quarantine':True}),

 # ---------------------------------------------------------------- ICICI
 ('ICICI_DR','ICICI','DEBIT','BANK',
  r'(?:Acct|A/c|Account)\s+[xX]*'+ACC+r'\s+debited\s+(?:with|for)\s+(?:INR|Rs)\.?\s*'+AMT,{'bal':BAL_AVL}),
 ('ICICI_CR','ICICI','CREDIT','BANK',
  r'(?:Acct|A/c|Account)\s+[xX]*'+ACC+r'\s+credited\s+with\s+(?:INR|Rs)\.?\s*'+AMT,{'bal':BAL_AVL}),
 ('ICICI_FASTAG','ICICI','DEBIT','FASTAG',
  r'Rs\.?\s*'+AMT+r'\s+paid\s+at\s+(?P<party>.+?)\s+for\s+\w+\s+on\s.*?ICICI\s+Bank\s+FASTag',
  {'bal':BAL_PLAIN,'fastag':True}),

 # ---------------------------------------------------------------- Axis
 # "INR 26.00 debited A/c no. XX0680 28-06-26, 14:23:22 UPI/P2M/654530038402/
 # NEW SILVER PAN SHOP Not you? SMS BLOCKUPI Cust ID to ... Axis Bank"
 ('AXIS_UPI_DEBIT','AXIS','DEBIT','BANK',
  r'INR\s*'+AMT+r'\s+debited\s+A/c\s+no\.?\s+[xX]*'+ACC+r'\s+\S+,\s+\S+\s+UPI/(?:P2A|P2M)/\d+/(?P<party>.+?)\s+Not\s+you',{}),
 # Credit wording carries a trailing "- Axis Bank" the debit form doesn't
 # (which is what tells the two apart), preceded by either "/<bank
 # code>/UPI" or "/<bank name>" depending on which Axis SMS revision sent
 # it - the party capture only needs to stop at the first "/" either way.
 ('AXIS_UPI_CREDIT','AXIS','CREDIT','BANK',
  r'INR\s*'+AMT+r'\s+credited\s+A/c\s+no\.?\s+[xX]*'+ACC+r'\s+\S+,\s+\S+\s+IST\s+UPI/(?:P2A|P2M)/\d+/(?P<party>[^/]+?)/.*?-\s*Axis\s+Bank',{}),
 # Non-UPI internal fund transfer credit ("Info - IFT/...") and a UPI credit
 # adjustment ("Info - UPI/CRADJ/...") share the same surrounding sentence;
 # neither names a party.
 ('AXIS_IFT_CREDIT','AXIS','CREDIT','BANK',
  r'INR\s*'+AMT+r'\s+credited\s+to\s+A/c\s+no\.?\s+[xX]*'+ACC+r'\s+on\s+\S+\s+at\s+\S+\s+IST\.\s+Info\s+-\s+',{}),
 # A newer, newline-separated Axis template: "Debit INR X\nAxis Bank A/c
 # XX0680\n<date> <time>\n<description>\nWhatsApp BAL to ...". Covers plain
 # UPI-less debits (GST/annual fee charges) and the account-side leg of
 # paying down a linked Axis credit card ("CreditCard Payment XX 6302") -
 # the latter is money leaving the BANK account, not a card's own balance,
 # so it must not be typed CARD (gCard's "credit\\s*card" would otherwise
 # misread "CreditCard Payment" as one via the generic fallback).
 ('AXIS_DEBIT_NL','AXIS','DEBIT','BANK',
  r'Debit\s+INR\s*'+AMT+r'\s+Axis\s+Bank\s+A/c\s+[xX]*'+ACC+r'\s+\S+\s+\S+\s+(?P<party>.+?)\s+WhatsApp',{}),

# ---- late-found formats
 ('KOTAK_DC_SPEND2','KOTAK','DEBIT','BANK',
  r"You've\s+spent\s+Rs\.?\s*"+AMT+r'\s+thru\s+Kotak\s+Bank\s+Debit\s+Card\s+[xX]*'+ACC+r'\s+at\s+(?P<party>.+?)\s+on\s',
  {'bal':BAL_AVL,'via_card':True}),
 ('HDFC_CHQ_DR','HDFC','DEBIT','BANK',
  r'Received\s+Chq#\s*\S+\s+of\s+INR\s*'+AMT+r'\s+for\s+payment.*?Paid\s+from\s+your\s+HDFC\s+Bank\s+A/c\s+[xX]*'+ACC,
  {'bal':BAL_AVL}),
]

CARD_RULES = [
 # HDFC credit card. "BLOCK CC" is the marker.
 *spend_pair('HDFC_CC_SPEND', 'HDFC', 'CARD_SPEND', 'CARD',
             r'HDFC\s+Bank\s+Card', 'CC'),
 # "Txn Rs.871.00 On HDFC Bank Card 9166 At 1mgtechnologies@ptybl by UPI
 # 233867284282 On 17-09" - the "by UPI <ref>" clause is optional so this
 # also reads a non-UPI POS spend in the same wording.
 ('HDFC_CC_TXN','HDFC','CARD_SPEND','CARD',
  r'Txn\s+'+CUR+r'\s*'+AMT+r'\s+On\s+HDFC\s+Bank\s+Card\s+[xX]*'+ACC+r'\s+At\s+(?P<party>.+?)\s+(?:by\s+UPI\s+\S+\s+)?On\s+\d',
  {'require':r'BLOCK\s+CC'}),
 ('HDFC_CC_PAY1','HDFC','CARD_PAYMENT','CARD',
  r'PAYMENT\s+OF\s+Rs\.?\s*'+AMT+r'\s+RECEIVED\s+TOWARDS\s+YOUR\s+CREDIT\s+CARD\s+ENDING\s+WITH\s+'+ACC,
  {'avl':AVL_LIMIT}),
 ('HDFC_CC_PAY2','HDFC','CARD_PAYMENT','CARD',
  r'Payment\s+of\s+Rs\.?\s*'+AMT+r'\s+was\s+credited\s+to\s+your\s+card\s+ending\s+'+ACC,{}),
 ('HDFC_CC_PAY3','HDFC','CARD_PAYMENT','CARD',
  r'Online\s+Payment\s+of\s+Rs\.?\s*'+AMT+r'\s+vide\s+Ref#\s*\S+\s+was\s+credited\s+to\s+your\s+card\s+ending\s+'+ACC,{}),
 ('HDFC_CC_DUE','HDFC','CARD_STATEMENT','CARD',
  r'Amt\s+Due:\s*Rs\.?\s*'+AMT+r'\s+on\s+HDFC\s+Bank\s+Credit\s+Card\s+[xX]*'+ACC,{}),
 ('HDFC_CC_STMT','HDFC','CARD_STATEMENT','CARD',
  r'HDFC\s+Bank\s+Credit\s+Card\s+[xX]*'+ACC+r'\s+Statement:\s*Total\s+due(?:\s+amt)?:\s*Rs\.?\s*'+AMT,{}),

 # ---------------------------------------------------------------- ICICI
 ('ICICI_CC_SPEND1','ICICI','CARD_SPEND','CARD',
  CUR+r'\s*'+AMT+r'\s+spent\s+using\s+ICICI\s+Bank\s+Card\s+[xX]*'+ACC+r'\s+on\s+\S+\s+on\s+(?P<party>.+?)\.',
  {'avl':AVL_LIMIT}),
 ('ICICI_CC_SPEND2','ICICI','CARD_SPEND','CARD',
  CUR+r'\s*'+AMT+r'\s+spent\s+on\s+ICICI\s+Bank\s+Card\s+[xX]*'+ACC+r'\s+on\s+\S+\s+at\s+(?P<party>.+?)\.',
  {'avl':AVL_LIMIT}),
 ('ICICI_CC_PAY','ICICI','CARD_PAYMENT','CARD',
  r'Payment\s+of\s+Rs\.?\s*'+AMT+r'\s+has\s+been\s+received\s+on\s+your\s+ICICI\s+Bank\s+Credit\s+Card\s+[xX]*'+ACC,{}),
 ('ICICI_CC_REFUND','ICICI','CARD_REFUND','CARD',
  r'(?:Reversal\s+of\s+)?Rs\.?\s*'+AMT+r'\s+(?:cashback\s+)?credited\s+to\s+ICICI\s+Bank\s+Credit\s+Card\s+[xX]*'+ACC,{}),
 ('ICICI_CC_STMT','ICICI','CARD_STATEMENT','CARD',
  r'ICICI\s+Bank\s+Credit\s+Card\s+[xX]*'+ACC+r'\s+Statement.*?Total\s+of\s+Rs\.?\s*'+AMT,{}),
# ---- reversals
 ('ICICI_CC_REVERSED','ICICI','CARD_REFUND','CARD',
  r'transaction\s+of\s+'+CUR+r'\s*'+AMT+r'\s+on\s+ICICI\s+Bank\s+Credit\s+Card\s+[xX]*'+ACC+r'\s+at\s+(?P<party>.+?)\s+dated.*?has\s+been\s+reversed',
  {'avl':AVL_LIMIT}),
 ('HDFC_CC_REVERSED','HDFC','CARD_REFUND','CARD',
  r'Transaction\s+Reversed!\s*On\s+HDFC\s+Bank\s+CREDIT\s+Card\s+[xX]*'+ACC+r'\s+Amt:\s*Rs\.?\s*'+AMT+r'\s+By\s+(?P<party>.+?)\s+On\s',{}),

 # ---------------------------------------------------------------- Axis
 # "Spent Card no. XX6302 INR 1369.86 04-12-24 12:42:12 AIRTEL PAYM Avl Lmt
 # INR 47040.14 SMS BLOCK 6302 to ..."
 ('AXIS_CC_SPEND','AXIS','CARD_SPEND','CARD',
  r'Spent\s+Card\s+no\.?\s+[xX]*'+ACC+r'\s+'+CUR+r'\s*'+AMT+r'\s+\S+\s+\S+\s+(?P<party>.+?)\s+Avl\s+Lmt',
  {'avl':AVL_LIMIT}),
 ('AXIS_CC_DUE','AXIS','CARD_STATEMENT','CARD',
  r'Payment\s+of\s+INR\s*'+AMT+r'\s+for\s+Axis\s+Bank\s+Credit\s+Card\s+no\.?\s+[xX]*'+ACC+r'\s+is\s+due\s+on',{}),
 ('AXIS_CC_STMT','AXIS','CARD_STATEMENT','CARD',
  r'Statement\s+for\s+your\s+Axis\s+Bank\s+Credit\s+Card\s+[xX]*'+ACC+r'\s+of\s+INR\s*'+AMT+r'\s+has\s+been\s+generated',{}),

 # ---------------------------------------------------------------- SBI Card
 # SBI Card's own wording never puts a mask character directly before the
 # digits it reveals (e.g. "ending 8143", not "ending XX8143"), and often
 # reveals only the last two ("ending 43"). None of these can use the shared
 # ACC fragment (which requires a mask char before 4+ digits); a 2-digit
 # capture still resolves to no usable last4 via last4()'s own length floor,
 # so accepting it here costs nothing and captures kind/amount/party
 # correctly wherever SBI Card happens to reveal all four digits.
 ('SBICARD_SPEND','SBICARD','CARD_SPEND','CARD',
  CUR+r'\s*'+AMT+r'\s+spent\s+on\s+your\s+SBI\s+Credit\s+Card\s+ending\s+[xX]*(?P<acc>\d{2,})\s+at\s+(?P<party>.+?)\s+on\s',{}),
 ('SBICARD_PAY_AUTOSWEEP','SBICARD','CARD_PAYMENT','CARD',
  r'received\s+payment\s+of\s+Rs\.?\s*'+AMT+r'\s+via\s+Auto\s+Sweep\s+and\s+it\s+has\s+been\s+credited\s+to\s+your\s+SBI\s+Credit\s+Card\s+ending\s+[xX]*(?P<acc>\d{2,})\s+on\s',{}),
 # The completion half of the auto-debit reminder (see SBICARD_AUTODEBIT_DUE
 # below in BANK_RULES) - stands on its own since there's no UTR to pair the
 # two messages on.
 ('SBICARD_PAY_AUTODEBIT','SBICARD','CARD_PAYMENT','CARD',
  r'received\s+payment\s+of\s+Rs\.?\s*'+AMT+r'\s+via\s+Auto\s+Debit\s+for\s+your\s+SBI\s+Card\s+no\s+[xX]*(?P<acc>\d{2,})\s+on\s',{}),
 ('SBICARD_PAY_UPI','SBICARD','CARD_PAYMENT','CARD',
  r'received\s+payment\s+of\s+Rs\.?\s*'+AMT+r'\s+via\s+UPI\s+&\s+the\s+same\s+has\s+been\s+credited\s+to\s+your\s+SBI\s+Credit\s+Card',
  {'avl':AVL_LIMIT}),
 ('SBICARD_PAY_PROCESSED','SBICARD','CARD_PAYMENT','CARD',
  r'Dear\s+SBI\s+Cardholder,\s+payment\s+of\s+Rs\.?\s*'+AMT+r'\s+for\s+your\s+SBI\s+Credit\s+Card\s+has\s+been\s+successfully\s+processed',{}),
 # A real rule here (instead of leaning on KEEP_OVERRIDE's "Amt Due" rescue +
 # the generic fallback) is what stops "If not received" (about the e-mail)
 # from being misread as the direction verb, and the due amount from being
 # misread as a payment.
 ('SBICARD_CC_DUE','SBICARD','CARD_STATEMENT','CARD',
  r'E-statement\s+of\s+SBI\s+Credit\s+Card\s+ending\s+[xX]*(?P<acc>\d{2,})\s+dated\s+\S+\s+has\s+been\s+mailed.*?Total\s+Amt\s+Due\s+Rs\s*'+AMT,{}),
]

# ---------------------------------------------------------------- generic fallback
# Runs only when no template matched. Keeps the app working when a bank silently
# changes its wording, which is the normal failure mode for SMS parsers.
#
# The bare "credit" alternative exists for phrasing like "a credit of Rs.X",
# but it must not fire on the product name "Credit Card" - a purely
# promotional message ("...your SBI Credit Card xx8143 Trxn...") has no
# transaction in it at all, and would otherwise be read as money moving and
# spawn a phantom account for that card. "debit" gets no such guard: unlike
# "credit", it is how real debit-card transactions are narrated with no other
# verb at all (e.g. "...by SBI Debit Card X4267 done at...") - excluding it
# would silently drop those into Kind.UNKNOWN instead.
G_DEBIT = r'\b(debited|debit|spent|sent|withdrawn|paid|deducted|purchase|transferred)\b'
G_CREDIT = r'\b(credited|credit(?!\s*card)|received|deposited|refund|reversal)\b'
G_AMOUNT = r'(?P<cur>INR|Rs|(?<![A-Za-z])(?:' + '|'.join(FOREIGN_CODES) + r'))\.?\s*(?P<amt>\d[\d,]*(?:\.\d{1,2})?)'
G_ACCOUNT = r'(?:A/[Cc]|AC|a/c|Acct|Account|Card|card)\s*(?:No\.?|ending(?:\s+with)?)?\s*[*xX#]{1,}\s*(?P<acc>\d{4,})'
G_CARD_HINT = r'credit\s*card|BLOCK\s+CC'
# A bank-account message that explicitly says "debit card" (e.g. "withdrawn ...
# On HDFC Bank Debit Card xxNNNN", "... by SBI Debit Card XNNNN done at ...")
# is a debit/ATM card tied to a real account, same shape as the named
# HDFC_DC_*/KOTAK_DC_* rules. It is deliberately narrower than "any generic
# match keyed off the word Card" - a real credit card can also be captured via
# a bare "Card no. XXNNNN" wording that never says "credit card" (so it isn't
# caught by G_CARD_HINT either), and that must stay its own standalone
# account, not get silently folded away as if it were a debit card.
G_DEBIT_CARD_HINT = r'debit\s*card'
