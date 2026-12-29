from pathlib import Path
import base64
b=Path(__file__).resolve().parent
o=b.parent/'outputs'
def data(name):return base64.b64encode((b/'v2tests'/name).read_bytes()).decode()
(o/'Scan-Card.html').write_text((b/'card_scan.html').read_text('utf8').replace('TOPPAPER',data('tag-609.6-0.png')).replace('BOTPAPER',data('tag-609.6-1.png')),encoding='utf8')
