"""export.py weights.pt page.onnx"""
import torch,sys,numpy as np,onnxruntime as ort; from net import *
n=U2P(); n.load_state_dict(torch.load(sys.argv[1])); n.eval()
class W(nn.Module):
    def __init__(s,n): super().__init__(); s.n=n
    def forward(s,x): return torch.sigmoid(s.n(x))
w=W(n).eval()
x=torch.randn(1,3,320,320); torch.onnx.export(w,(x,),sys.argv[2],input_names=['photo'],output_names=['page'],opset_version=17,dynamo=False)
r=ort.InferenceSession(sys.argv[2]).run(None,{'photo':x.numpy()})[0]; import os; print('difference',abs(r-w(x).detach().numpy()).max(),os.path.getsize(sys.argv[2]))
