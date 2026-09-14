# -*- coding: utf-8 -*-
"""Single source of truth for SMS parsing. Kotlin is generated from this file."""

AMT = r'(?P<amt>-?\d[\d,]*(?:\.\d{1,2})?)'
# An account token: any run of 4 or more digits after the mask. The engine always
# takes the LAST four digits, so XX161111 gives 1111 and XXXXX424444 gives 4444.
ACC = r'(?P<acc>\d{4,})'

BANK_TAGS = [
    ('HDFCBK', 'HDFC'), ('HDFCBN', 'HDFC'), ('HDFCBA', 'HDFC'), ('HDFCSL', 'HDFC'),
    ('KOTAKB', 'KOTAK'), ('KOTAKM', 'KOTAK'), ('KOTAK', 'KOTAK'),
    ('ICICIT', 'ICICI'), ('ICICIB', 'ICICI'), ('ICICIN', 'ICICI'), ('ICICI', 'ICICI'),
    ('UCOBNK', 'UCO'), ('UCOBK', 'UCO'),
    ('SBIINB', 'SBI'), ('SBIUPI', 'SBI'), ('CBSSBI', 'SBI'), ('ATMSBI', 'SBI'),
    ('SBIPSG', 'SBI'), ('SBIBNK', 'SBI'), ('SBICRD', 'SBICARD'),
    ('AXISBK', 'AXIS'), ('AXISBN', 'AXIS'), ('AXIS', 'AXIS'),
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
]
KEEP_OVERRIDE = [r'having balance Rs', r'Statement is sent', r'Amt Due']

BAL_AVL = r'Avl\.?\s*(?:Bal|bal|Balance)\.?\s*(?:in your A/c is\s*)?[:\s]*(?:INR|Rs)?\.?\s*(?P<bal>-?\d[\d,]*(?:\.\d{1,2})?)'
BAL_PLAIN = r'\bBal\.?[:\s]*(?:INR|Rs)?\.?\s*(?P<bal>-?\d[\d,]*(?:\.\d{1,2})?)'
AVL_LIMIT = r'(?:Avl|Available)\.?\s*(?:Limit|Lmt|LIMIT)\s*(?:IS)?[:\s]*(?:INR|Rs)?\.?\s*(?P<avl>-?\d[\d,]*(?:\.\d{1,2})?)'

# id, bank, kind, acct, pattern, extras
# Every pattern uses NAMED groups only. Group order can never break a rule again.
RULES = [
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
 # HDFC debit card. The money leaves the bank account. "BLOCK DC" is the marker.
 ('HDFC_DC_ATM','HDFC','DEBIT','BANK',
  r'Rs\.?\s*'+AMT+r'\s+withdrawn\s+from\s+HDFC\s+Bank\s+Card\s+[xX]*'+ACC+r'\s+at\s+(?P<party>.+?)\s+on\s',
  {'bal':BAL_AVL,'via_card':True}),
 ('HDFC_DC_ATM2','HDFC','DEBIT','BANK',
  r'Withdrawn\s+Rs\.?\s*'+AMT+r'\s+From\s+HDFC\s+Bank\s+Card\s+[xX]*'+ACC+r'\s+At\s+(?P<party>.+?)\s+On\s',
  {'require':r'BLOCK\s+DC','bal':BAL_PLAIN,'via_card':True}),
 ('HDFC_DC_SPEND','HDFC','DEBIT','BANK',
  r'Spent\s+Rs\.?\s*'+AMT+r'\s+(?:On|From)\s+HDFC\s+Bank\s+Card\s+[xX]*'+ACC+r'\s+At\s+(?P<party>.+?)\s+On\s',
  {'require':r'BLOCK\s+DC','bal':BAL_PLAIN,'via_card':True}),
 ('HDFC_DC_SPEND2','HDFC','DEBIT','BANK',
  r'Rs\.?\s*'+AMT+r'\s+spent\s+on\s+HDFC\s+Bank\s+Card\s+[xX]*'+ACC+r'\s+at\s+(?P<party>.+?)\s+on\s',
  {'require':r'BLOCK\s+DC','bal':BAL_PLAIN,'via_card':True}),
 # HDFC credit card. "BLOCK CC" is the marker.
 ('HDFC_CC_SPEND','HDFC','CARD_SPEND','CARD',
  r'Spent\s+Rs\.?\s*'+AMT+r'\s+(?:On|From)\s+HDFC\s+Bank\s+Card\s+[xX]*'+ACC+r'\s+At\s+(?P<party>.+?)\s+On\s',
  {'require':r'BLOCK\s+CC'}),
 ('HDFC_CC_SPEND2','HDFC','CARD_SPEND','CARD',
  r'Rs\.?\s*'+AMT+r'\s+spent\s+on\s+HDFC\s+Bank\s+Card\s+[xX]*'+ACC+r'\s+at\s+(?P<party>.+?)\s+on\s',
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

 # ---------------------------------------------------------------- Kotak
 ('KOTAK_UPI_OUT','KOTAK','DEBIT','BANK',
  r'Sent\s+Rs\.?\s*'+AMT+r'\s+from\s+Kotak\s+Bank\s+A/?[Cc]\s+[xX]*'+ACC+r'\s+to\s+(?P<party>.+?)\s+on\s',{}),
 ('KOTAK_UPI_IN','KOTAK','CREDIT','BANK',
  r'Received\s+Rs\.?\s*'+AMT+r'\s+in\s+your\s+Kotak\s+Bank\s+A/?[Cc]\s+[xX]*'+ACC+r'\s+from\s+(?P<party>.+?)\s+on\s',{}),
 ('KOTAK_NACH_IN','KOTAK','CREDIT','BANK',
  r'INR\s*'+AMT+r'\s+is\s+credited\s+to\s+your\s+Account\s+[xX]*'+ACC+r'\s+on\s+\S+\s+towards\s+(?P<party>.+?)\s+Kotak',{}),
 ('KOTAK_NEFT_IN','KOTAK','CREDIT','BANK',
  r'Rs\.?\s*'+AMT+r'\s+credited\s+to\s+your\s+Kotak\s+Bank\s+a/c\s+[xX]*'+ACC+r'\s+via\s+(?P<party>\S+)',{}),
 ('KOTAK_EMI_DR','KOTAK','DEBIT','BANK',
  r'INR\s*'+AMT+r'\s+is\s+debited\s+from\s+Kotak\s+Bank\s+A/c\s+[xX]*'+ACC+r'\s+towards\s+(?P<party>.{1,60})',{}),
 ('KOTAK_EMI_DR2','KOTAK','DEBIT','BANK',
  r'Amount\s+of\s+Rs\.?\s*'+AMT+r'\s+has\s+been\s+debited\s+from\s+your\s+Kotak\s+bank\s+account\s+[xX]*'+ACC+r'\s+on\s+\S+\s+towards\s+(?P<party>.{1,60})',{}),
 ('KOTAK_PG_DR','KOTAK','DEBIT','BANK',
  r'Rs\.?\s*'+AMT+r'\s+debited\s+from\s+A/C\s+[xX]*'+ACC+r'\s+via\s+Kotak\s+Bank\s+(?P<party>PG)',{}),
 ('KOTAK_DC_SPEND','KOTAK','DEBIT','BANK',
  r'Rs\.?\s*'+AMT+r'\s+spent\s+(?:on|using)\s+Kotak\s+Bank\s+Debit\s+Card\s+[xX]*'+ACC+r'\s+(?:at|on)\s+(?P<party>.+?)\s+on\s',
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

 # ---------------------------------------------------------------- ICICI
 ('ICICI_CC_SPEND1','ICICI','CARD_SPEND','CARD',
  r'(?P<cur>INR|USD|Rs\.?)\s*'+AMT+r'\s+spent\s+using\s+ICICI\s+Bank\s+Card\s+[xX]*'+ACC+r'\s+on\s+\S+\s+on\s+(?P<party>.+?)\.',
  {'avl':AVL_LIMIT}),
 ('ICICI_CC_SPEND2','ICICI','CARD_SPEND','CARD',
  r'(?P<cur>INR|USD|Rs\.?)\s*'+AMT+r'\s+spent\s+on\s+ICICI\s+Bank\s+Card\s+[xX]*'+ACC+r'\s+on\s+\S+\s+at\s+(?P<party>.+?)\.',
  {'avl':AVL_LIMIT}),
 ('ICICI_CC_PAY','ICICI','CARD_PAYMENT','CARD',
  r'Payment\s+of\s+Rs\.?\s*'+AMT+r'\s+has\s+been\s+received\s+on\s+your\s+ICICI\s+Bank\s+Credit\s+Card\s+[xX]*'+ACC,{}),
 ('ICICI_CC_REFUND','ICICI','CARD_REFUND','CARD',
  r'(?:Reversal\s+of\s+)?Rs\.?\s*'+AMT+r'\s+(?:cashback\s+)?credited\s+to\s+ICICI\s+Bank\s+Credit\s+Card\s+[xX]*'+ACC,{}),
 ('ICICI_CC_STMT','ICICI','CARD_STATEMENT','CARD',
  r'ICICI\s+Bank\s+Credit\s+Card\s+[xX]*'+ACC+r'\s+Statement.*?Total\s+of\s+Rs\.?\s*'+AMT,{}),
 ('ICICI_DR','ICICI','DEBIT','BANK',
  r'(?:Acct|A/c|Account)\s+[xX]*'+ACC+r'\s+debited\s+(?:with|for)\s+(?:INR|Rs)\.?\s*'+AMT,{'bal':BAL_AVL}),
 ('ICICI_CR','ICICI','CREDIT','BANK',
  r'(?:Acct|A/c|Account)\s+[xX]*'+ACC+r'\s+credited\s+with\s+(?:INR|Rs)\.?\s*'+AMT,{'bal':BAL_AVL}),
 ('ICICI_FASTAG','ICICI','DEBIT','FASTAG',
  r'Rs\.?\s*'+AMT+r'\s+paid\s+at\s+(?P<party>.+?)\s+for\s+\w+\s+on\s.*?ICICI\s+Bank\s+FASTag',
  {'bal':BAL_PLAIN,'fastag':True}),
# ---- reversals and late-found formats
 ('ICICI_CC_REVERSED','ICICI','CARD_REFUND','CARD',
  r'transaction\s+of\s+(?P<cur>INR|USD|Rs\.?)\s*'+AMT+r'\s+on\s+ICICI\s+Bank\s+Credit\s+Card\s+[xX]*'+ACC+r'\s+at\s+(?P<party>.+?)\s+dated.*?has\s+been\s+reversed',
  {'avl':AVL_LIMIT}),
 ('HDFC_CC_REVERSED','HDFC','CARD_REFUND','CARD',
  r'Transaction\s+Reversed!\s*On\s+HDFC\s+Bank\s+CREDIT\s+Card\s+[xX]*'+ACC+r'\s+Amt:\s*Rs\.?\s*'+AMT+r'\s+By\s+(?P<party>.+?)\s+On\s',{}),
 ('KOTAK_DC_SPEND2','KOTAK','DEBIT','BANK',
  r"You've\s+spent\s+Rs\.?\s*"+AMT+r'\s+thru\s+Kotak\s+Bank\s+Debit\s+Card\s+[xX]*'+ACC+r'\s+at\s+(?P<party>.+?)\s+on\s',
  {'bal':BAL_AVL,'via_card':True}),
 ('HDFC_CHQ_DR','HDFC','DEBIT','BANK',
  r'Received\s+Chq#\s*\S+\s+of\s+INR\s*'+AMT+r'\s+for\s+payment.*?Paid\s+from\s+your\s+HDFC\s+Bank\s+A/c\s+[xX]*'+ACC,
  {'bal':BAL_AVL}),
]

# ---------------------------------------------------------------- generic fallback
# Runs only when no template matched. Keeps the app working when a bank silently
# changes its wording, which is the normal failure mode for SMS parsers.
G_DEBIT = r'\b(debited|debit|spent|sent|withdrawn|paid|deducted|purchase|transferred)\b'
G_CREDIT = r'\b(credited|credit|received|deposited|refund|reversal)\b'
G_AMOUNT = r'(?:INR|Rs|USD)\.?\s*(?P<amt>\d[\d,]*(?:\.\d{1,2})?)'
G_ACCOUNT = r'(?:A/[Cc]|AC|a/c|Acct|Account|Card|card)\s*(?:No\.?|ending(?:\s+with)?)?\s*[*xX#]{1,}\s*(?P<acc>\d{4,})'
G_CARD_HINT = r'credit\s*card|BLOCK\s+CC'

# A bank's reply to a balance enquiry. Used only inside the reply window, so it can
# afford to be broad: we already know we asked this bank for a balance.
# Tried first: the number must carry a currency word. This is what stops the
# account digits in "Avl Bal in your A/c XX2222 is Rs 4,120.50" being read as 68.
BAL_REPLY_CUR = (r'(?:Avl|Available|Clear|Closing|Current|Total)?\s*'
                 r'(?:Bal|Balance|BALANCE)\b.{0,40}?(?:INR|Rs)\.?\s*'
                 r'(?P<bal>-?\d[\d,]*(?:\.\d{1,2})?)')
# Fallback for banks that print a bare number, such as "Avl bal 2010.22".
BAL_REPLY = (r'(?:Avl|Available|Clear|Closing|Current|Total)?\s*'
             r'(?:Bal|Balance|BALANCE)\.?\s*'
             r'[^0-9\-]{0,18}(?P<bal>-?\d[\d,]*(?:\.\d{1,2})?)')

# ---------------------------------------------------------------- balance reply
OTP_GUARD = r'\bOTP\b|do not share'
BAL_STRONG_KEYS = (r'(avl\.?\s*bal|available\s*bal|closing\s*bal|current\s*bal'
                   r'|clear\s*bal|total\s*bal|a/?c\s*bal)')
BAL_ANY_KEY = r'\bbal(?:ance)?\b'
BAL_CUR_NUM = r'(?:INR|Rs)\.?\s*(?P<bal>-?\d[\d,]*(?:\.\d{1,2})?)'
BAL_BARE_NUM = r'(?<![xX*\d])(?P<bal>-?\d[\d,]*\.\d{1,2})'
