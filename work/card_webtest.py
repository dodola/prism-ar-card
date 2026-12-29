from playwright.sync_api import sync_playwright
from card_verify_pose import *
with sync_playwright() as pw:
    browser=pw.chromium.launch(channel='chrome',headless=True)
    page=browser.new_page()
    for w,h in [(1366,768),(1920,1080),(820,600),(420,865)]:
        page.set_viewport_size(dict(width=w,height=h))
        page.goto((root.parent/'outputs/Scan-Card.html').as_uri())
        page.wait_for_timeout(120)
        img=c.imdecode(np.frombuffer(page.screenshot(path=root/f'v2tests/web-{w}.png'),np.uint8),1)
        mask,lock,q=pose(img,w*.9)
        print(w,h,'locked',mask,lock,np.round(q),page.evaluate('document.documentElement.scrollWidth'))
        assert lock==2 and mask==3
    page.set_viewport_size(dict(width=1280,height=720))
    page.locator('#size').focus()
    page.keyboard.press('Home')
    print('slider',page.locator('#scale').inner_text())
    page.locator('#full').click();page.wait_for_timeout(300)
    print('full',page.locator('#full').inner_text())
    page.locator('#full').click();page.wait_for_timeout(300)
    print('back',page.locator('#full').inner_text())
    browser.close()
