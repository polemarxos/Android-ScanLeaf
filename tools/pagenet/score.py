"""Compares four corners with the true ones."""
import cv2, numpy as np
def quad(m,t=.5):  # mask -> quad 0..1
    H,W=m.shape; c,_=cv2.findContours((m>t).astype(np.uint8),cv2.RETR_EXTERNAL,cv2.CHAIN_APPROX_NONE)
    if not c: return None
    c=cv2.convexHull(max(c,key=cv2.contourArea)); p=cv2.arcLength(c,True)
    for e in np.linspace(.01,.2,40):
        a=cv2.approxPolyDP(c,e*p,True)
        if len(a)<=4: break
    if len(a)!=4: a=cv2.boxPoints(cv2.minAreaRect(c)).reshape(-1,1,2)
    return a.reshape(4,2).astype(np.float32)/[W,H]
def iou(a,b):
    m=lambda q:cv2.fillPoly(np.zeros((400,400),np.uint8),[np.int32(cv2.convexHull(np.clip(np.nan_to_num(np.float32(q)),-1,2)*400))],1)>0
    if a is None: return 0
    a,b=m(a),m(b); return (a&b).sum()/max(1,(a|b).sum())
