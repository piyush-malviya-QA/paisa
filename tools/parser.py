import re
from rules import *

_noise = [re.compile(p, re.I) for p in NOISE]
_keep = [re.compile(p, re.I) for p in KEEP_OVERRIDE]
_rules = [(rid, bank, kind, acct, re.compile(pat, re.I | re.S), ex)
          for rid, bank, kind, acct, pat, ex in RULES]
_g_debit = re.compile(G_DEBIT, re.I)
_g_credit = re.compile(G_CREDIT, re.I)
_g_amount = re.compile(G_AMOUNT, re.I)
_g_account = re.compile(G_ACCOUNT, re.I)
_g_card = re.compile(G_CARD_HINT, re.I)
_bal_avl = re.compile(BAL_AVL, re.I)
_bal_plain = re.compile(BAL_PLAIN, re.I)
_avl_limit = re.compile(AVL_LIMIT, re.I)


def num(s):
    if s is None: return None
    try: return float(str(s).replace(',', '').strip())
    except ValueError: return None


def last4(s):
    if s is None: return None
    d = ''.join(ch for ch in str(s) if ch.isdigit())
    return d[-4:] if len(d) >= 4 else None


def bank_of(sender):
    s = str(sender).upper()
    for tag, b in BANK_TAGS:
        if tag in s: return b
    return None


def _g(m, name):
    try:
        v = m.group(name)
        return v
    except Exception:
        return None


def parse(sender, body, ts=None):
    if not isinstance(body, str) or not body.strip(): return None
    bank = bank_of(sender)
    if not bank: return None
    text = re.sub(r'\s+', ' ', body).strip()

    if not any(k.search(text) for k in _keep):
        if any(n.search(text) for n in _noise): return None

    for rid, rbank, kind, acct, rx, ex in _rules:
        if rbank != bank: continue
        req = ex.get('require')
        if req and not re.search(req, text, re.I): continue
        m = rx.search(text)
        if not m: continue

        amount = None if ex.get('no_amount') else num(_g(m, 'amt'))
        acc4 = 'FASTAG' if ex.get('fastag') else last4(_g(m, 'acc'))

        bal = num(_g(m, 'bal'))
        if bal is None and ex.get('bal'):
            bm = re.search(ex['bal'], text, re.I)
            if bm: bal = num(bm.group('bal'))
        avl = None
        if ex.get('avl'):
            am = re.search(ex['avl'], text, re.I)
            if am: avl = num(am.group('avl'))

        cur = 'USD' if (_g(m, 'cur') or '').upper().startswith('USD') else 'INR'
        party = (_g(m, 'party') or '').strip() or None
        if party: party = re.sub(r'\s{2,}', ' ', party)[:60]

        conf = 1.0
        if acc4 is None: conf -= 0.5
        if amount is None and kind != 'BALANCE': conf -= 0.5
        if cur != 'INR': conf -= 0.4

        return dict(rule=rid, bank=bank, kind=kind, acct=acct, last4=acc4,
                    amount=amount, currency=cur, balance=bal, avl_limit=avl,
                    party=party, via_card=bool(ex.get('via_card')),
                    confidence=round(conf, 2), ts=ts, body=body, generic=False)

    # ---------------- generic fallback: unseen wording from a known bank
    am = _g_amount.search(text)
    ac = _g_account.search(text)
    if am:
        dr = _g_debit.search(text)
        cr = _g_credit.search(text)
        direction = None
        if dr and not cr: direction = 'DEBIT'
        elif cr and not dr: direction = 'CREDIT'
        elif dr and cr: direction = 'DEBIT' if dr.start() < cr.start() else 'CREDIT'
        if direction:
            is_card = bool(_g_card.search(text))
            acct = 'CARD' if is_card else 'BANK'
            kind = ('CARD_SPEND' if direction == 'DEBIT' else 'CARD_PAYMENT') if is_card else direction
            bal = None
            bm = _bal_avl.search(text) or _bal_plain.search(text)
            if bm: bal = num(bm.group('bal'))
            avm = _avl_limit.search(text)
            acc4 = last4(ac.group('acc')) if ac else None
            conf = 0.7 if acc4 else 0.45
            return dict(rule='GENERIC', bank=bank, kind=kind, acct=acct, last4=acc4,
                        amount=num(am.group('amt')), currency='INR', balance=bal,
                        avl_limit=num(avm.group('avl')) if avm else None,
                        party=None, via_card=False, confidence=conf, ts=ts,
                        body=body, generic=True)

    return dict(rule=None, bank=bank, kind='UNKNOWN', acct=None, last4=None,
                amount=None, currency='INR', balance=None, avl_limit=None,
                party=None, via_card=False, confidence=0.0, ts=ts,
                body=body, generic=False)
